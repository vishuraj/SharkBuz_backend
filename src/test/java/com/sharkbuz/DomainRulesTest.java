package com.sharkbuz;

import com.sharkbuz.catalogue.domain.PrintMethod;
import com.sharkbuz.catalogue.domain.Product;
import com.sharkbuz.catalogue.domain.ProductPrintMethod;
import com.sharkbuz.design.application.DesignValidationService.ArtworkSummary;
import com.sharkbuz.order.domain.OrderStatus;
import com.sharkbuz.pricing.application.PrintMethodRecommender;
import com.sharkbuz.pricing.application.PrintMethodRecommender.Recommendation;
import com.sharkbuz.production.domain.ProductionJob;
import com.sharkbuz.shared.Hmac;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit tests for pricing/recommendation rules, state machines and webhook signing (SRS 14). */
class DomainRulesTest {

    private final PrintMethodRecommender recommender = new PrintMethodRecommender();

    private static ProductPrintMethod method(String code, String price, String photo, String setup, int minQty,
                                             Integer maxColors, boolean photoOk, boolean darkOk, int quality) {
        PrintMethod pm = new PrintMethod();
        pm.setCode(code);
        pm.setName(code);
        pm.setCustomerLabel(code + " label");
        ProductPrintMethod m = new ProductPrintMethod();
        m.setPrintMethod(pm);
        m.setPricePerArea(new BigDecimal(price));
        m.setPhotoSurcharge(new BigDecimal(photo));
        m.setSetupFee(new BigDecimal(setup));
        m.setMinQty(minQty);
        m.setMaxColors(maxColors);
        m.setSupportsPhoto(photoOk);
        m.setSupportsDarkGarments(darkOk);
        m.setQualityScore(quality);
        return m;
    }

    private static Product tee() {
        Product p = new Product();
        p.getPrintMethods().addAll(List.of(
                method("DTG", "160", "25", "0", 1, null, true, false, 4),
                method("DTF", "175", "20", "0", 1, null, true, true, 4),
                method("SCREEN", "60", "0", "1200", 20, 4, false, true, 5)));
        return p;
    }

    private static ArtworkSummary art(boolean photo, int colors) {
        return new ArtworkSummary(List.of("FRONT"), photo ? 1 : 0, photo ? 0 : 1, photo, colors, 30);
    }

    @Test
    void recommendsFullColourOnLightGarmentForSinglePhotoPrint() {
        Recommendation r = recommender.recommend(tee(), "#FFFFFF", art(true, 99), 1, null);
        assertThat(r.selected().getPrintMethod().getCode()).isEqualTo("DTG");
        assertThat(r.compatible()).hasSize(2);
        assertThat(r.excluded()).extracting(PrintMethodRecommender.Excluded::code).contains("SCREEN");
    }

    @Test
    void excludesMethodsThatCannotPrintOnDarkGarments() {
        Recommendation r = recommender.recommend(tee(), "#141414", art(true, 99), 1, null);
        assertThat(r.selected().getPrintMethod().getCode()).isEqualTo("DTF");
        assertThat(r.excluded()).extracting(PrintMethodRecommender.Excluded::code).contains("DTG");
    }

    @Test
    void prefersScreenPrintForBulkSimpleArtwork() {
        Recommendation r = recommender.recommend(tee(), "#FFFFFF", art(false, 2), 50, null);
        assertThat(r.selected().getPrintMethod().getCode()).isEqualTo("SCREEN");
    }

    @Test
    void honoursCompatibleCustomerOverrideOnly() {
        Recommendation ok = recommender.recommend(tee(), "#FFFFFF", art(false, 1), 1, "DTF");
        assertThat(ok.selected().getPrintMethod().getCode()).isEqualTo("DTF");
        assertThat(ok.overridden()).isTrue();
        Recommendation ignored = recommender.recommend(tee(), "#FFFFFF", art(false, 1), 1, "SCREEN");
        assertThat(ignored.selected().getPrintMethod().getCode()).isNotEqualTo("SCREEN");
    }

    @Test
    void blocksWhenNoMethodIsCompatible() {
        Product p = new Product();
        p.getPrintMethods().add(method("SCREEN", "60", "0", "1200", 20, 4, false, true, 5));
        Recommendation r = recommender.recommend(p, "#FFFFFF", art(true, 99), 1, null);
        assertThat(r.printable()).isFalse();
    }

    @Test
    void amortisesSetupFeeAcrossQuantity() {
        ProductPrintMethod screen = method("SCREEN", "60", "0", "1200", 20, 4, false, true, 5);
        assertThat(PrintMethodRecommender.unitCost(screen, 1, false, 50)).isEqualByComparingTo("84.00");
    }

    @Test
    void orderStateMachineRejectsIllegalTransitions() {
        assertThat(OrderStatus.PENDING_PAYMENT.canMoveTo(OrderStatus.PAID)).isTrue();
        assertThat(OrderStatus.PENDING_PAYMENT.canMoveTo(OrderStatus.SHIPPED)).isFalse();
        assertThat(OrderStatus.IN_PRODUCTION.customerCancellable()).isFalse();
        assertThat(OrderStatus.REFUNDED.next()).isEmpty();
    }

    @Test
    void productionJobStateMachineRequiresQcBeforePacking() {
        assertThat(ProductionJob.Status.PRINTING.canMoveTo(ProductionJob.Status.PACKED)).isFalse();
        assertThat(ProductionJob.Status.QC_PASSED.canMoveTo(ProductionJob.Status.PACKED)).isTrue();
    }

    @Test
    void webhookSignatureVerification() {
        String body = "{\"id\":\"evt_1\"}";
        String sig = Hmac.sign("secret", body);
        assertThat(Hmac.verify("secret", body, sig)).isTrue();
        assertThat(Hmac.verify("secret", body + " ", sig)).isFalse();
        assertThat(Hmac.verify("other", body, sig)).isFalse();
        assertThat(Hmac.verify("secret", body, null)).isFalse();
    }
}
