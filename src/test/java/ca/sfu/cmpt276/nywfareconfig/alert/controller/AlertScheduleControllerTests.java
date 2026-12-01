package ca.sfu.cmpt276.nywfareconfig.alert.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import ca.sfu.cmpt276.nywfareconfig.alert.dto.AlertForm;
import ca.sfu.cmpt276.nywfareconfig.alert.model.AlertStatus;
import ca.sfu.cmpt276.nywfareconfig.alert.model.ServiceAlert;
import ca.sfu.cmpt276.nywfareconfig.alert.repository.TenantHolidayRepository;
import ca.sfu.cmpt276.nywfareconfig.alert.service.HolidayService;
import ca.sfu.cmpt276.nywfareconfig.alert.repository.ServiceAlertRepository;
import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertLimits;
import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertService;
import ca.sfu.cmpt276.nywfareconfig.caracal.CaracalApiClient;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalCatalogDtos.ProductSummary;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalCatalogDtos.SiteSummary;
import ca.sfu.cmpt276.nywfareconfig.caracal.exception.CaracalUnavailableException;
import ca.sfu.cmpt276.nywfareconfig.fare.model.GridMode;
import ca.sfu.cmpt276.nywfareconfig.security.AppUserDetails;
import ca.sfu.cmpt276.nywfareconfig.security.model.AppUser;
import ca.sfu.cmpt276.nywfareconfig.security.model.Role;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.Tenant;
import ca.sfu.cmpt276.nywfareconfig.tenant.service.TenantService;

// Iteration 3 alert stories: schedule (4.4), holidays (4.7), preview (4.8), archive and copy (4.9),
// change review and history (4.10), end date and showing now (4.11)
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:alert-schedule-test;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
    "spring.session.jdbc.initialize-schema=embedded"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AlertScheduleControllerTests {

    private static final AppUserDetails OPERATOR = new AppUserDetails(
        new AppUser("operator@example.com", "operator", "password", Role.OPERATOR, true));
    private static final AppUserDetails ADMIN = new AppUserDetails(
        new AppUser("admin@example.com", "admin", "password", Role.CLIENT_SERVICES, true));

    private static final String TENANT = "NYW_SANDBOX";
    private static final String ROUTE = "PIER11:HOB14ST";
    private static final String NO_TENANT = "No Tenant Selected";
    private static final Tenant MOCK_TENANT = new Tenant(
        TENANT, "New York Waterway Sandbox", "USD", "en-US", GridMode.OD, true, List.of("en-US", "es"));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AlertService alertService;

    @Autowired
    private ServiceAlertRepository alertRepository;

    @Autowired
    private HolidayService holidayService;

    @Autowired
    private TenantHolidayRepository holidayRepository;

    @MockitoBean
    private TenantService tenantService;

    // Stands in for the live Caracal site-list and product-list; FareService reads from it
    @MockitoBean
    private CaracalApiClient caracal;

    private MockHttpSession session;
    private Cookie cookie;

    @BeforeEach
    void selectTenant() throws Exception {
        when(tenantService.getAvailableTenants()).thenReturn(List.of(MOCK_TENANT));
        when(tenantService.getTenantByCode(TENANT)).thenReturn(MOCK_TENANT);
        when(caracal.fetchSites(TENANT)).thenReturn(List.of(
            new SiteSummary("PIER11", "Pier 11", null),
            new SiteSummary("HOB14ST", "Hoboken 14th St", null),
            new SiteSummary("EDGEWTR", "Edgewater", null)));
        when(caracal.fetchProducts(TENANT)).thenReturn(List.of(
            new ProductSummary("ADULT_ONEWAY", "Adult One-Way", true),
            new ProductSummary("OLD_PASS", "Old Pass", false)));
        alertRepository.deleteAll();
        holidayRepository.deleteAll();
        session = new MockHttpSession();
        cookie = mockMvc.perform(post("/context/tenant").session(session).with(user(OPERATOR)).with(csrf())
                .param("tenant", TENANT)
                .param("returnUrl", "/fares/alerts"))
            .andExpect(status().is3xxRedirection())
            .andReturn().getResponse().getCookie("SESSION");
    }

    // Request in the session that has NYW_SANDBOX selected
    private MockHttpServletRequestBuilder inTenant(MockHttpServletRequestBuilder builder, AppUserDetails who) {
        // tenantCode is the hidden field the alert form posts back
        builder.session(session).with(user(who)).with(csrf()).param("tenantCode", TENANT);
        if (cookie != null) {
            builder.cookie(cookie);
        }
        return builder;
    }

    private ServiceAlert saveDraft(String message) {
        AlertForm form = new AlertForm();
        form.setRouteKeys(List.of(ROUTE));
        form.text("en").setMessage(message);
        assertTrue(alertService.save(TENANT, null, form, "test", List.of("en", "es")).isEmpty());
        return alertService.list(TENANT, message, null, null).get(0);
    }

    private ServiceAlert reload(ServiceAlert alert) {
        return alertRepository.findById(alert.getId()).orElseThrow();
    }

    // Story 4.4
    @Test
    void scheduleFieldsAreSaved() throws Exception {
        mockMvc.perform(inTenant(post("/fares/alerts"), OPERATOR)
                .param("routeKeys", ROUTE)
                .param("_closedDays", "on")
                .param("closedDays", "TUESDAY", "THURSDAY")
                .param("serviceStart", "06:00")
                .param("serviceEnd", "21:30")
                .param("showOnHolidays", "true")
                .param("endDate", "2027-01-31")
                .param("texts[en].message", "Not scheduled today"))
            .andExpect(status().is3xxRedirection());

        ServiceAlert saved = alertService.list(TENANT, "Not scheduled today", null, null).get(0);
        assertEquals(EnumSet.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), saved.getClosedDays());
        assertEquals(LocalTime.of(6, 0), saved.getServiceStart());
        assertEquals(LocalTime.of(21, 30), saved.getServiceEnd());
        assertTrue(saved.isShowOnHolidays());
        assertEquals("2027-01-31", saved.getEndDate().toString());
    }

    @Test
    void scheduleWithNoRulesIsRejected() throws Exception {
        mockMvc.perform(inTenant(post("/fares/alerts"), OPERATOR)
                .param("routeKeys", ROUTE)
                .param("_closedDays", "on")
                .param("texts[en].message", "No rules"))
            .andExpect(status().isOk())
            .andExpect(view().name("alerts/form"))
            .andExpect(content().string(containsString("Choose at least one rule for when this alert shows.")));
        assertTrue(alertRepository.findAll().isEmpty());
    }

    @Test
    void formShowsDayBoxesAndPreview() throws Exception {
        mockMvc.perform(inTenant(get("/fares/alerts/new"), OPERATOR))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Route does not run on")))
            .andExpect(content().string(containsString("When will this show?")))
            .andExpect(content().string(containsString("value=\"SATURDAY\" checked")));
    }

    // Story 4.8
    @Test
    void previewReturnsFourteenDaysAndTestResult() throws Exception {
        mockMvc.perform(inTenant(post("/fares/alerts/preview"), OPERATOR)
                .param("_closedDays", "on")
                .param("closedDays", "SATURDAY", "SUNDAY")
                .param("testAt", "2026-12-05T10:00"))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith("application/json"))
            .andExpect(content().string(containsString("\"shows\":true")))
            .andExpect(content().string(containsString("Not scheduled on Saturday")))
            .andExpect(content().string(containsString("Valid Monday")));
    }

    @Test
    void previewReportsScheduleErrors() throws Exception {
        mockMvc.perform(inTenant(post("/fares/alerts/preview"), OPERATOR)
                .param("_closedDays", "on"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Choose at least one rule")));
    }

    // Story 4.7
    @Test
    void holidaysCanBeAddedAndRemoved() throws Exception {
        mockMvc.perform(inTenant(post("/fares/alerts/holidays"), OPERATOR)
                .param("date", "2026-12-25").param("recurring", "true").param("name", "Christmas Day"))
            .andExpect(redirectedUrl("/fares/alerts/holidays"));
        assertEquals(1, holidayService.list(TENANT).size());
        assertTrue(holidayService.calendar(TENANT).test(java.time.LocalDate.of(2030, 12, 25)));

        mockMvc.perform(inTenant(get("/fares/alerts/holidays"), OPERATOR))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Christmas Day")))
            .andExpect(content().string(containsString("Every year")));

        Long id = holidayService.list(TENANT).get(0).getId();
        mockMvc.perform(inTenant(post("/fares/alerts/holidays/" + id + "/remove"), OPERATOR))
            .andExpect(redirectedUrl("/fares/alerts/holidays"));
        assertTrue(holidayService.list(TENANT).isEmpty());
    }

    @Test
    void duplicateOrBlankHolidayIsRejected() {
        assertTrue(holidayService.add(TENANT, "2026-11-26", false, "Thanksgiving", "test").isEmpty());
        assertEquals(List.of("That date is already on the holiday list."),
            holidayService.add(TENANT, "2026-11-26", false, "Again", "test"));
        assertEquals(List.of("Give the holiday a name.", "Enter a valid date."),
            holidayService.add(TENANT, "", false, " ", "test"));
    }

    // Story 4.9
    @Test
    void archivedTabShowsWhoArchivedAndWhatReplacedIt() throws Exception {
        ServiceAlert live = saveDraft("Old wording");
        alertService.publish(TENANT, List.of(live.getId()), "admin@example.com");
        AlertForm edit = AlertForm.from(reload(live));
        edit.text("en").setMessage("New wording");
        alertService.save(TENANT, live.getId(), edit, "test", List.of("en", "es"));
        ServiceAlert draft = alertService.findPendingReplacement(TENANT, live.getId()).orElseThrow();
        alertService.publish(TENANT, List.of(draft.getId()), "admin@example.com");

        mockMvc.perform(inTenant(get("/fares/alerts"), OPERATOR).param("status", "ARCHIVED"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Old wording")))
            .andExpect(content().string(containsString("By admin@example.com")))
            .andExpect(content().string(containsString("Replaced by #" + draft.getId())))
            .andExpect(content().string(containsString("Copy as draft")));
    }

    @Test
    void copyAsDraftMakesANewSeparateDraft() throws Exception {
        ServiceAlert live = saveDraft("Copy me");
        alertService.publish(TENANT, List.of(live.getId()), "admin");
        alertService.archive(TENANT, live.getId(), "admin");

        mockMvc.perform(inTenant(post("/fares/alerts/" + live.getId() + "/copy"), OPERATOR))
            .andExpect(status().is3xxRedirection());

        List<ServiceAlert> drafts = alertService.list(TENANT, "Copy me", AlertStatus.DRAFT, null);
        assertEquals(1, drafts.size());
        assertEquals(null, drafts.get(0).getReplacesAlertId());
        assertEquals(reload(live).getRouteKeys(), drafts.get(0).getRouteKeys());
        assertEquals(AlertStatus.ARCHIVED, reload(live).getStatus());
    }

    // Story 4.10
    @Test
    void replacementDraftShowsChangesAndHistory() throws Exception {
        ServiceAlert live = saveDraft("Before change");
        alertService.publish(TENANT, List.of(live.getId()), "admin@example.com");
        AlertForm edit = AlertForm.from(reload(live));
        edit.text("en").setMessage("After change");
        alertService.save(TENANT, live.getId(), edit, "editor@example.com", List.of("en", "es"));
        ServiceAlert draft = alertService.findPendingReplacement(TENANT, live.getId()).orElseThrow();

        mockMvc.perform(inTenant(get("/fares/alerts/" + draft.getId() + "/details"), OPERATOR))
            .andExpect(status().isOk())
            .andExpect(view().name("alerts/details"))
            .andExpect(content().string(containsString("Changes from live alert")))
            .andExpect(content().string(containsString("Before change")))
            .andExpect(content().string(containsString("After change")))
            .andExpect(content().string(containsString("Made active")))
            .andExpect(content().string(containsString("Created as an edit of #" + live.getId())))
            .andExpect(content().string(containsString("editor@example.com")));

        // The list sends a replacement draft to the review page instead of making it active in one click
        mockMvc.perform(inTenant(get("/fares/alerts"), OPERATOR))
            .andExpect(content().string(containsString("Review changes")));
    }

    @Test
    void detailsForMissingAlertRedirects() throws Exception {
        mockMvc.perform(inTenant(get("/fares/alerts/99999/details"), OPERATOR))
            .andExpect(redirectedUrl("/fares/alerts"));
    }

    // Story 4.11
    @Test
    void showingNowListsActiveAlertsThatMatchNow() throws Exception {
        AlertForm always = new AlertForm();
        always.setRouteKeys(List.of(ROUTE));
        always.setClosedDays(List.of(DayOfWeek.values()).subList(0, 6));
        always.text("en").setMessage("Closed most days");
        assertTrue(alertService.save(TENANT, null, always, "test", List.of("en")).isEmpty());
        ServiceAlert alert = alertService.list(TENANT, "Closed most days", null, null).get(0);

        // Not active yet, so riders don't see it
        mockMvc.perform(inTenant(get("/fares/alerts/now"), OPERATOR))
            .andExpect(status().isOk())
            .andExpect(content().string(not(containsString("Closed most days"))));

        alertService.publish(TENANT, List.of(alert.getId()), "admin");
        boolean sunday = ca.sfu.cmpt276.nywfareconfig.alert.service.AlertSchedule.now().getDayOfWeek()
            == DayOfWeek.SUNDAY;
        mockMvc.perform(inTenant(get("/fares/alerts/now"), OPERATOR))
            .andExpect(status().isOk())
            .andExpect(content().string(sunday ? not(containsString("Closed most days"))
                : containsString("Closed most days")));
    }

    @Test
    void endedAlertIsMarkedInList() throws Exception {
        AlertForm form = new AlertForm();
        form.setRouteKeys(List.of(ROUTE));
        form.setStartDate("2020-01-01");
        form.setEndDate("2020-12-31");
        form.text("en").setMessage("Long gone");
        assertTrue(alertService.save(TENANT, null, form, "test", List.of("en")).isEmpty());
        ServiceAlert alert = alertService.list(TENANT, "Long gone", null, null).get(0);
        alertService.publish(TENANT, List.of(alert.getId()), "admin");

        mockMvc.perform(inTenant(get("/fares/alerts"), OPERATOR))
            .andExpect(content().string(containsString("Ended")))
            .andExpect(content().string(containsString("Ends Dec 31, 2020")));
    }
}
