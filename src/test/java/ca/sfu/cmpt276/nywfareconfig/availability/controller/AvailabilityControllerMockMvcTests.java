
package ca.sfu.cmpt276.nywfareconfig.availability.controller;

import org.springframework.test.context.ActiveProfiles;

import ca.sfu.cmpt276.nywfareconfig.availability.model.AvailabilityRule;
import ca.sfu.cmpt276.nywfareconfig.availability.repository.AvailabilityRuleRepository;
import ca.sfu.cmpt276.nywfareconfig.caracal.CaracalApiClient;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalCatalogDtos;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalSimulationDtos;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalZonalDtos;
import ca.sfu.cmpt276.nywfareconfig.caracal.exception.CaracalUnavailableException;
import ca.sfu.cmpt276.nywfareconfig.fare.dto.FareStatus;
import ca.sfu.cmpt276.nywfareconfig.fare.model.DraftStatus;
import ca.sfu.cmpt276.nywfareconfig.fare.model.FareAction;
import ca.sfu.cmpt276.nywfareconfig.fare.model.FareDraft;
import ca.sfu.cmpt276.nywfareconfig.fare.model.GridMode;
import ca.sfu.cmpt276.nywfareconfig.fare.repository.FareDraftRepository;
import ca.sfu.cmpt276.nywfareconfig.security.AppUserDetails;
import ca.sfu.cmpt276.nywfareconfig.security.model.AppUser;
import ca.sfu.cmpt276.nywfareconfig.security.model.Role;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.Tenant;
import ca.sfu.cmpt276.nywfareconfig.tenant.service.TenantService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:availability-test;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
    "spring.session.jdbc.initialize-schema=embedded"
})
@ActiveProfiles("test")
class AvailabilityControllerMockMvcTests {

    private static final String TENANT = "NYW_SANDBOX";
    private static final String ZONAL_TENANT = "METRA";
    private static final AppUserDetails OPERATOR = new AppUserDetails(
        new AppUser("operator@nyw.com", "operator", "password", Role.OPERATOR, true)
    );
    private static final AppUserDetails CLIENT_SERVICES_ADMIN = new AppUserDetails(
        new AppUser("admin@nyw.com", "admin", "password", Role.CLIENT_SERVICES, true)
    );
    private static final Tenant MOCK_TENANT = new Tenant(
        TENANT, "New York Waterway Sandbox", "USD", "en-US", GridMode.OD, true, List.of("en-US", "es"));
    private static final Tenant MOCK_ZONAL_TENANT = new Tenant(
        ZONAL_TENANT, "Metra Commuter Rail", "USD", "en-US", GridMode.ZONAL, true, List.of("en-US"));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AvailabilityRuleRepository availabilityRuleRepository;

    @Autowired
    private FareDraftRepository fareDraftRepository;

    @MockitoBean
    private TenantService tenantService;

    @MockitoBean
    private CaracalApiClient caracalApiClient;

    private MockHttpSession session;
    private Cookie cookie;

    @BeforeEach
    void setUp() throws Exception {
        when(tenantService.getAvailableTenants()).thenReturn(List.of(MOCK_TENANT, MOCK_ZONAL_TENANT));
        when(tenantService.getTenantByCode(TENANT)).thenReturn(MOCK_TENANT);
        when(tenantService.getTenantByCode(ZONAL_TENANT)).thenReturn(MOCK_ZONAL_TENANT);

        when(caracalApiClient.fetchSites(TENANT)).thenReturn(List.of(
                new CaracalCatalogDtos.SiteSummary("MIDTOWN", "Midtown / W. 39th St", ZoneId.of("America/New_York")),
                new CaracalCatalogDtos.SiteSummary("PAULSHK", "Paulus Hook", ZoneId.of("America/New_York")),
                new CaracalCatalogDtos.SiteSummary("HOBOKEN", "Hoboken Terminal", ZoneId.of("America/New_York")),
                new CaracalCatalogDtos.SiteSummary("UNSERVED", "Disconnected Pier", ZoneId.of("America/New_York"))
        ));

        when(caracalApiClient.fetchProducts(TENANT)).thenReturn(List.of(
                new CaracalCatalogDtos.ProductSummary("ADULT_ONEWAY", "Adult One-Way", true),
                new CaracalCatalogDtos.ProductSummary("FULL_MONTHLY", "Full Monthly Pass", true)
        ));

        when(caracalApiClient.fetchRateTable(new CaracalCatalogDtos.RateTableGetRequest(TENANT, "RT-MIDTOWN")))
                .thenReturn(Optional.of(List.of(
                        new CaracalCatalogDtos.RateAssignmentSummary("assignment-1", "ADULT_ONEWAY", "VALUE", "OD-ADULT_ONEWAY"),
                        new CaracalCatalogDtos.RateAssignmentSummary("assignment-2", "FULL_MONTHLY", "NOT_SOLD", "OD-FULL_MONTHLY")
                )));

        when(caracalApiClient.simulatePrice(any())).thenReturn(
                new CaracalSimulationDtos.PriceSimulationResult(
                        new CaracalSimulationDtos.PriceSimulateResponse(
                                new CaracalSimulationDtos.PricingDetail("OD-ADULT_ONEWAY", new BigDecimal("13.25"), new BigDecimal("13.25"))),
                        null));
        // Caracal returns "not sold" with a space: HOBOKEN should remain a connected destination
        when(caracalApiClient.simulatePrice(argThat(req ->
                req != null && req.dimensions() != null && "HOBOKEN".equals(req.dimensions().get("DEST")))))
                .thenReturn(new CaracalSimulationDtos.PriceSimulationResult(null, "product is not sold on this route"));
        when(caracalApiClient.simulatePrice(argThat(req ->
                req != null && req.dimensions() != null && "UNSERVED".equals(req.dimensions().get("DEST")))))
                .thenReturn(new CaracalSimulationDtos.PriceSimulationResult(
                        null, "no PriceRule matched the resolved dimension context"));

        availabilityRuleRepository.deleteAll();
        fareDraftRepository.deleteAll();
        session = new MockHttpSession();
        cookie = mockMvc.perform(post("/context/tenant")
                .session(session)
                .with(user(OPERATOR))
                .with(csrf())
                .param("tenant", TENANT)
                .param("returnUrl", "/availability"))
            .andExpect(status().is3xxRedirection())
            .andReturn()
            .getResponse()
            .getCookie("SESSION");
    }

    private MockHttpServletRequestBuilder inTenant(MockHttpServletRequestBuilder builder) {
        builder.session(session).with(user(OPERATOR)).with(csrf());
        if (cookie != null) {
            builder.cookie(cookie);
        }
        return builder;
    }

    @Test
    void noTenantShowsSelectTenantPrompt() throws Exception {
        mockMvc.perform(get("/availability").with(user(OPERATOR)))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("No Tenant Selected")));
    }

    @Test
    void selectedTenantLoadsCatalogOnceFiltersDisconnectedRoutesAndRespectsDate() throws Exception {
        String payload = """
            [
              {
                "siteCode": "MIDTOWN",
                "productCode": "ADULT_ONEWAY",
                "available": true,
                "conditionType": "RECURRING_WEEKLY",
                "daysOfWeek": [1, 2, 3, 4, 5],
                "startTime": "06:00:00",
                "endTime": "22:00:00"
              }
            ]
            """;

        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUCCESS"))
            .andExpect(jsonPath("$.message").value("1 availability rule(s) saved to staged drafts."));

        // Weekday (2026-11-26 is Thursday): ADULT_ONEWAY is active; PAULSHK and HOBOKEN ("not sold") stay, UNSERVED excluded
        String html = mockMvc.perform(inTenant(get("/availability?site=MIDTOWN&pricingDate=2026-11-26")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("ADULT_ONEWAY")))
            .andExpect(content().string(containsString("Mon, Tue, Wed, Thu, Fri (06:00-22:00)")))
            .andExpect(content().string(containsString("Staged")))
            .andReturn()
            .getResponse()
            .getContentAsString();

        // Single-pass loader calls fetchSites, fetchProducts, and fetchRateTable at most once per GET
        verify(caracalApiClient, times(1)).fetchSites(TENANT);
        verify(caracalApiClient, times(1)).fetchProducts(TENANT);
        verify(caracalApiClient, times(1)).fetchRateTable(
                new CaracalCatalogDtos.RateTableGetRequest(TENANT, "RT-MIDTOWN"));

        verify(caracalApiClient, atLeastOnce()).simulatePrice(argThat(req ->
                req != null
                        && req.at() != null
                        && req.at().startsWith("2026-11-26T00:00:00")
                        && "UNATTENDED".equals(req.channel())));

        int destStart = html.indexOf("id=\"destSelect\"");
        int destEnd = html.indexOf("</select>", destStart);
        assertThat(destStart).isPositive();
        String destDropdownHtml = html.substring(destStart, destEnd);
        assertThat(destDropdownHtml).contains("Paulus Hook (PAULSHK)");
        assertThat(destDropdownHtml).contains("Hoboken Terminal (HOBOKEN)");
        assertThat(destDropdownHtml).doesNotContain("Disconnected Pier (UNSERVED)");

        // Weekend (2026-11-28 is Saturday): weekday-only rule is marked Closed on Selected Date
        mockMvc.perform(inTenant(get("/availability?site=MIDTOWN&pricingDate=2026-11-28")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Closed on Selected Date")));
    }

    @Test
    void singleDestinationFareDraftAndRouteSpecificRuleDoNotOverwriteAllRoutes() throws Exception {
        // Pending FareDraft disabling ADULT_ONEWAY only on MIDTOWN -> PAULSHK
        fareDraftRepository.save(new FareDraft(
                TENANT,
                "operator@nyw.com",
                GridMode.OD,
                "MIDTOWN",
                "PAULSHK",
                "ADULT_ONEWAY",
                null,
                new BigDecimal("13.25"),
                null,
                FareStatus.NOT_SOLD,
                FareAction.STATUS_TOGGLE,
                DraftStatus.PENDING
        ));

        // On All Destinations (ALL), ADULT_ONEWAY remains checked (Available)
        String allDestHtml = mockMvc.perform(inTenant(get("/availability?site=MIDTOWN&dest=ALL&pricingDate=2026-11-26")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
        assertThat(allDestHtml).contains("id=\"toggle-ADULT_ONEWAY\"");
        assertThat(allDestHtml).doesNotContain("id=\"toggle-ADULT_ONEWAY\" data-product=\"ADULT_ONEWAY\" checked=\"checked\"");
        // Verify toggle is checked on ALL
        int allToggleIdx = allDestHtml.indexOf("id=\"toggle-ADULT_ONEWAY\"");
        String allInputTag = allDestHtml.substring(allToggleIdx, allDestHtml.indexOf(">", allToggleIdx) + 1);
        assertThat(allInputTag).contains("checked");

        // On dest=PAULSHK, single-destination FareDraft overlays ADULT_ONEWAY as unchecked (Unavailable)
        String paulshkHtml = mockMvc.perform(inTenant(get("/availability?site=MIDTOWN&dest=PAULSHK&pricingDate=2026-11-26")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
        int destToggleIdx = paulshkHtml.indexOf("id=\"toggle-ADULT_ONEWAY\"");
        String destInputTag = paulshkHtml.substring(destToggleIdx, paulshkHtml.indexOf(">", destToggleIdx) + 1);
        assertThat(destInputTag).doesNotContain("checked");

        // Stage a route-specific AvailabilityRule override on MIDTOWN->PAULSHK for FULL_MONTHLY
        String routeRulePayload = """
            [
              {
                "siteCode": "MIDTOWN",
                "routeCode": "MIDTOWN->PAULSHK",
                "productCode": "FULL_MONTHLY",
                "available": true
              }
            ]
            """;
        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(routeRulePayload))
            .andExpect(status().isOk());

        // Route view (dest=PAULSHK) shows FULL_MONTHLY checked, while ALL view leaves FULL_MONTHLY unchecked
        String routeViewHtml = mockMvc.perform(inTenant(get("/availability?site=MIDTOWN&dest=PAULSHK&pricingDate=2026-11-26")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
        int routeMonthlyIdx = routeViewHtml.indexOf("id=\"toggle-FULL_MONTHLY\"");
        assertThat(routeViewHtml.substring(routeMonthlyIdx, routeViewHtml.indexOf(">", routeMonthlyIdx) + 1)).contains("checked");

        String allViewHtml = mockMvc.perform(inTenant(get("/availability?site=MIDTOWN&dest=ALL&pricingDate=2026-11-26")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
        int allMonthlyIdx = allViewHtml.indexOf("id=\"toggle-FULL_MONTHLY\"");
        assertThat(allViewHtml.substring(allMonthlyIdx, allViewHtml.indexOf(">", allMonthlyIdx) + 1)).doesNotContain("checked");
    }

    @Test
    void clearConditionResetsTemporalRuleAndValidationRejectsInvalidPayloads() throws Exception {
        // 1. Stage a recurring rule, then clearCondition: true removes it
        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    [
                      {
                        "siteCode": "MIDTOWN",
                        "productCode": "ADULT_ONEWAY",
                        "available": true,
                        "conditionType": "RECURRING_WEEKLY",
                        "daysOfWeek": [1, 2, 3, 4, 5]
                      }
                    ]
                    """))
            .andExpect(status().isOk());

        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    [
                      {
                        "siteCode": "MIDTOWN",
                        "productCode": "ADULT_ONEWAY",
                        "available": true,
                        "clearCondition": true
                      }
                    ]
                    """))
            .andExpect(status().isOk());

        assertThat(availabilityRuleRepository.findByTenantCodeAndSiteCodeAndRouteCodeAndProductCode(
                TENANT, "MIDTOWN", "ALL", "ADULT_ONEWAY"))
            .isPresent()
            .get()
            .satisfies(rule -> assertThat(rule.getTemporalCondition()).isNull());

        mockMvc.perform(inTenant(get("/availability?site=MIDTOWN&pricingDate=2026-11-28")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("All Days Active")));

        // 2. Empty [] payload -> 400 Bad Request
        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("[]"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value("ERROR"));

        // 3. @NotBlank productCode missing -> 400 Bad Request
        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    [{ "siteCode": "MIDTOWN", "productCode": "", "available": true }]
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value("ERROR"));

        // 4. endDate < startDate -> 400 Bad Request
        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    [
                      {
                        "siteCode": "MIDTOWN",
                        "productCode": "ADULT_ONEWAY",
                        "available": true,
                        "conditionType": "TEMPORARY_PROMO",
                        "startDate": "2026-12-15",
                        "endDate": "2026-12-01"
                      }
                    ]
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value("ERROR"));

        // 5. Empty daysOfWeek on RECURRING_WEEKLY -> 400 Bad Request
        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    [
                      {
                        "siteCode": "MIDTOWN",
                        "productCode": "ADULT_ONEWAY",
                        "available": true,
                        "conditionType": "RECURRING_WEEKLY",
                        "daysOfWeek": []
                      }
                    ]
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value("ERROR"));
    }

    @Test
    void temporaryPromoDateBoundsAndDiscardPendingDraftsOnly() throws Exception {
        AvailabilityRule publishedRule = new AvailabilityRule(TENANT, "MIDTOWN", "ALL", "FULL_MONTHLY", true);
        publishedRule.setPendingPublish(false);
        availabilityRuleRepository.save(publishedRule);

        String promoPayload = """
            [
              {
                "siteCode": "MIDTOWN",
                "productCode": "ADULT_ONEWAY",
                "available": true,
                "conditionType": "TEMPORARY_PROMO",
                "startDate": "2026-12-01",
                "endDate": "2026-12-15"
              }
            ]
            """;

        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(promoPayload))
            .andExpect(status().isOk());

        String insideHtml = mockMvc.perform(inTenant(get("/availability?site=MIDTOWN&pricingDate=2026-12-05")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Promo (2026-12-01 to 2026-12-15)")))
            .andReturn()
            .getResponse()
            .getContentAsString();
        assertThat(insideHtml).doesNotContain("Closed on Selected Date");

        mockMvc.perform(inTenant(get("/availability?site=MIDTOWN&pricingDate=2026-12-20")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Closed on Selected Date")));

        mockMvc.perform(inTenant(post("/availability/api/discard"))
                .param("site", "MIDTOWN")
                .param("route", "ALL"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUCCESS"));

        List<AvailabilityRule> remaining = availabilityRuleRepository.findByTenantCodeAndSiteCode(TENANT, "MIDTOWN");
        assertThat(remaining).hasSize(1);
        assertThat(remaining.get(0).getProductCode()).isEqualTo("FULL_MONTHLY");
        assertThat(remaining.get(0).isPendingPublish()).isFalse();
    }

    @Test
    void zonalTenantEvaluatesCrossZonePairsAndDoesNotLeakZonalFareDraftsAcrossStations() throws Exception {
        when(caracalApiClient.fetchSites(ZONAL_TENANT)).thenReturn(List.of(
                new CaracalCatalogDtos.SiteSummary("UNION", "Chicago Union Station", ZoneId.of("America/Chicago"))
        ));
        when(caracalApiClient.fetchProducts(ZONAL_TENANT)).thenReturn(List.of(
                new CaracalCatalogDtos.ProductSummary("ONE_WAY", "One-Way Ticket", true)
        ));
        when(caracalApiClient.fetchStationZoneBindings(ZONAL_TENANT)).thenReturn(List.of(
                new CaracalZonalDtos.SiteDimensionBinding("UNION", "ORIGIN_ZONE", "ZONE_A")
        ));
        when(caracalApiClient.fetchZones(ZONAL_TENANT)).thenReturn(List.of(
                new CaracalZonalDtos.DimensionValueSummary("ZONE_A", "Zone A"),
                new CaracalZonalDtos.DimensionValueSummary("ZONE_B", "Zone B")
        ));
        // Intra-zone ZONE_A -> ZONE_A is unpriced, but cross-zone ZONE_A -> ZONE_B is priced
        when(caracalApiClient.simulatePrice(argThat(req ->
                req != null && req.dimensions() != null
                        && "ZONE_A".equals(req.dimensions().get("ORIGIN_ZONE"))
                        && "ZONE_A".equals(req.dimensions().get("DEST_ZONE")))))
                .thenReturn(new CaracalSimulationDtos.PriceSimulationResult(null, "no PriceRule matched"));

        // A Zonal FareDraft on ZONE_C -> ZONE_D = NOT_SOLD must not overwrite UNION (ZONE_A)
        fareDraftRepository.save(new FareDraft(
                ZONAL_TENANT,
                "operator@nyw.com",
                GridMode.ZONAL,
                "ZONE_C",
                "ZONE_D",
                "ONE_WAY",
                "TIER_1",
                new BigDecimal("5.50"),
                null,
                FareStatus.NOT_SOLD,
                FareAction.STATUS_TOGGLE,
                DraftStatus.PENDING
        ));

        MockHttpSession zonalSession = new MockHttpSession();
        Cookie zonalCookie = mockMvc.perform(post("/context/tenant")
                .session(zonalSession)
                .with(user(OPERATOR))
                .with(csrf())
                .param("tenant", ZONAL_TENANT)
                .param("returnUrl", "/availability"))
            .andExpect(status().is3xxRedirection())
            .andReturn()
            .getResponse()
            .getCookie("SESSION");

        MockHttpServletRequestBuilder zonalGet = get("/availability?site=UNION&pricingDate=2026-11-26")
                .session(zonalSession)
                .with(user(OPERATOR));
        if (zonalCookie != null) {
            zonalGet.cookie(zonalCookie);
        }

        String zonalHtml = mockMvc.perform(zonalGet)
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("ZONAL AVAILABILITY")))
            .andExpect(content().string(containsString("ONE_WAY")))
            .andReturn()
            .getResponse()
            .getContentAsString();
        int toggleIdx = zonalHtml.indexOf("id=\"toggle-ONE_WAY\"");
        assertThat(zonalHtml.substring(toggleIdx, zonalHtml.indexOf(">", toggleIdx) + 1)).contains("checked");

        MockHttpServletRequestBuilder zonalStage = post("/availability/api/stage")
                .session(zonalSession)
                .with(user(OPERATOR))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    [
                      {
                        "siteCode": "UNION",
                        "productCode": "ONE_WAY",
                        "available": false
                      }
                    ]
                    """);
        if (zonalCookie != null) {
            zonalStage.cookie(zonalCookie);
        }

        mockMvc.perform(zonalStage)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    void caracalOutageShowsErrorBannerInsteadOfFallback() throws Exception {
        when(caracalApiClient.fetchSites(TENANT))
                .thenThrow(new CaracalUnavailableException("Unable to reach the Caracal platform.", new RuntimeException()));

        mockMvc.perform(inTenant(get("/availability")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Unable to reach the Caracal platform.")));
    }

    @Test
    void operatorCannotPhaseOutOrReactivateWhileClientServicesCan() throws Exception {
        String phaseOutPayload = """
            [
              {
                "siteCode": "MIDTOWN",
                "routeCode": "ALL",
                "productCode": "FULL_MONTHLY",
                "available": false,
                "phasedOut": true
              }
            ]
            """;

        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(phaseOutPayload))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value("ERROR"));

        AvailabilityRule phasedOut = new AvailabilityRule(TENANT, "MIDTOWN", "ALL", "FULL_MONTHLY", false);
        phasedOut.setPhasedOut(true);
        availabilityRuleRepository.save(phasedOut);

        String reactivatePayload = """
            [
              {
                "siteCode": "MIDTOWN",
                "routeCode": "ALL",
                "productCode": "FULL_MONTHLY",
                "available": true,
                "phasedOut": false
              }
            ]
            """;

        mockMvc.perform(inTenant(post("/availability/api/stage"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(reactivatePayload))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value("ERROR"));

        MockHttpSession adminSession = new MockHttpSession();
        Cookie adminCookie = mockMvc.perform(post("/context/tenant")
                .session(adminSession)
                .with(user(CLIENT_SERVICES_ADMIN))
                .with(csrf())
                .param("tenant", TENANT)
                .param("returnUrl", "/availability"))
            .andReturn()
            .getResponse()
            .getCookie("SESSION");

        MockHttpServletRequestBuilder adminPost = post("/availability/api/stage")
                .session(adminSession)
                .with(user(CLIENT_SERVICES_ADMIN))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(reactivatePayload);

        if (adminCookie != null) {
            adminPost.cookie(adminCookie);
        }

        mockMvc.perform(adminPost)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    void stageWithoutCsrfIsRejected() throws Exception {
        mockMvc.perform(post("/availability/api/stage")
                .with(user(OPERATOR))
                .contentType(MediaType.APPLICATION_JSON)
                .content("[]"))
            .andExpect(status().isForbidden());
    }
}
