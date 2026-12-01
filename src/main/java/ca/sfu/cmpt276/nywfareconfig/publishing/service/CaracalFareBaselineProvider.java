package ca.sfu.cmpt276.nywfareconfig.publishing.service;

import java.math.BigDecimal;
import java.util.List;


import org.springframework.stereotype.Service;

import ca.sfu.cmpt276.nywfareconfig.caracal.CaracalApiClient;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalCatalogDtos;
import ca.sfu.cmpt276.nywfareconfig.fare.model.FareDraft;
import ca.sfu.cmpt276.nywfareconfig.fare.model.GridMode;

@Service
public class CaracalFareBaselineProvider implements FareBaselineProvider {

    

    

    private final CaracalApiClient caracalApiClient;

    public CaracalFareBaselineProvider(CaracalApiClient caracalApiClient) {
        this.caracalApiClient = caracalApiClient;
    }

    @Override
    public BigDecimal getBaselinePrice(FareDraft draft) {
        if (draft == null) {
            throw new IllegalArgumentException("Fare draft cannot be null.");
        }

        if (draft.getGridMode() != GridMode.OD) {
            throw new UnsupportedOperationException(
                    "Live baseline pricing currently supports O-D fares only.");
        }

        String tenantCode = draft.getTenantCode();

        String originCode = resolveSiteCode(
                tenantCode, draft.getOriginIdentifier());

        String destCode = resolveSiteCode(
                tenantCode, draft.getDestIdentifier());

        String productCode = resolveProductCode(
                tenantCode, draft.getProductCode());

        return caracalApiClient.fetchBaselinePrice(
                tenantCode,
                originCode,
                destCode,
                productCode
        );
    }

    private String resolveSiteCode(String tenantCode, String identifier) {
        List<CaracalCatalogDtos.SiteSummary> sites =
                caracalApiClient.fetchSites(tenantCode);

        String resolvedIdentifier = identifier;

        return sites.stream()
                .filter(site ->
                        resolvedIdentifier.equalsIgnoreCase(site.siteCode())
                        || resolvedIdentifier.equalsIgnoreCase(site.name()))
                .map(CaracalCatalogDtos.SiteSummary::siteCode)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown Caracal site: " + identifier));
    }

    private String resolveProductCode(String tenantCode, String identifier) {
        List<CaracalCatalogDtos.ProductSummary> products =
                caracalApiClient.fetchProducts(tenantCode);

        String resolvedIdentifier = identifier;

        return products.stream()
                .filter(product ->
                        resolvedIdentifier.equalsIgnoreCase(product.code()))
                .map(CaracalCatalogDtos.ProductSummary::code)
                .findFirst()
                .orElseGet(() ->
                        resolveProductByName(products, resolvedIdentifier));
    }

    private String resolveProductByName(
            List<CaracalCatalogDtos.ProductSummary> products,
            String identifier) {

        List<CaracalCatalogDtos.ProductSummary> matches =
                products.stream()
                        .filter(product ->
                                identifier.equalsIgnoreCase(product.name()))
                        .toList();

        if (matches.size() != 1) {
            throw new IllegalArgumentException(
                    "Cannot uniquely resolve Caracal product: " + identifier);
        }

        return matches.get(0).code();
    }
}


