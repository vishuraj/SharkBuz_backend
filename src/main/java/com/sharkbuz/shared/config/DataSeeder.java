package com.sharkbuz.shared.config;

import com.sharkbuz.catalogue.api.CatalogueDtos.*;
import com.sharkbuz.catalogue.application.CatalogueService;
import com.sharkbuz.catalogue.domain.CatalogueRepositories.CategoryRepository;
import com.sharkbuz.catalogue.domain.Product;
import com.sharkbuz.catalogue.domain.ProductOption.Value;
import com.sharkbuz.identity.domain.Address;
import com.sharkbuz.identity.domain.IdentityRepositories.AddressRepository;
import com.sharkbuz.identity.domain.IdentityRepositories.UserRepository;
import com.sharkbuz.identity.domain.User;
import com.sharkbuz.pricing.application.PricingSettingsService;
import com.sharkbuz.pricing.application.PricingSettingsService.PromotionRequest;
import com.sharkbuz.pricing.application.PricingSettingsService.SettingsRequest;
import com.sharkbuz.pricing.domain.PricingSettings.QuantityBand;
import com.sharkbuz.pricing.domain.Promotion;
import com.sharkbuz.production.domain.Partner;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.security.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Seeds the whiteboard catalogue (T-shirts live first, other families as "coming soon"),
 * print methods, partners, pricing rules and demo accounts on an empty database.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataSeeder implements ApplicationRunner {
    private final CategoryRepository categories;
    private final CatalogueService catalogue;
    private final PricingSettingsService pricing;
    private final UserRepository users;
    private final AddressRepository addresses;
    private final Partner.Repo partners;
    private final PasswordEncoder encoder;
    private final PlatformTransactionManager tm;

    @org.springframework.beans.factory.annotation.Value("${sharkbuz.seed.enabled:true}")
    private boolean enabled;

    private final Map<String, UUID> cat = new HashMap<>();

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled || categories.count() > 0) return;
        log.info("Seeding SharkBuz demo data...");
        new TransactionTemplate(tm).executeWithoutResult(s -> {
            seedMethods();
            seedPartnersAndUsers();
            seedPricing();
            seedCategories();
            seedProducts();
        });
        log.info("Seed complete. Admin: admin@sharkbuz.com / Admin@123  Customer: demo@sharkbuz.com / Demo@1234");
    }

    // ------------------------------------------------------------------ print methods

    private void seedMethods() {
        method("DTG", "Direct-to-Garment", "Vivid Full-Colour Print",
                "Ink printed straight into the fabric. Soft to the touch and brilliant for photos and detailed artwork.",
                "Photos & detailed art on light fabrics");
        method("DTF", "Direct-to-Film Transfer", "Durable Transfer Print",
                "A vibrant, stretch-friendly transfer that looks great on any fabric colour and lasts wash after wash.",
                "Any fabric colour, small runs");
        method("SCREEN", "Screen Printing", "Bulk Screen Print",
                "Classic layered ink with rich, solid colour - the best value for larger quantities of simple artwork.",
                "20+ pieces with up to 4 colours");
        method("PUFF", "Puff Print", "Raised 3D Print",
                "Special ink that rises when cured for a bold, textured, raised finish.", "Bold text & logos");
        method("EMBROIDERY", "Embroidery", "Premium Embroidery",
                "Stitched thread for a premium, long-lasting finish with real texture.", "Logos on polos, caps & hoodies");
        method("SUBLIMATION", "Dye Sublimation", "Wrap-Around Print",
                "Ink bonded into specially coated surfaces for vivid edge-to-edge colour that won't peel.",
                "Mugs, mouse pads & coated items");
        method("UV", "UV Direct Print", "Hard-Surface Print",
                "Instantly cured ink printed directly onto hard surfaces for a crisp, scratch-resistant finish.",
                "Bottles, phone covers & hard goods");
    }

    private void method(String code, String name, String label, String desc, String bestFor) {
        catalogue.savePrintMethod(null, new PrintMethodUpsert(code, name, label, desc, bestFor, true));
    }

    // ------------------------------------------------------------------ partners & users

    private void seedPartnersAndUsers() {
        Partner primary = partner("PrintHub Apparel (Sandbox)", "printhub", "Tiruppur",
                List.of("DTG", "DTF", "SCREEN", "PUFF", "EMBROIDERY"), true, false);
        partner("MugMasters Hard Goods (Sandbox)", "mugmasters", "Bengaluru",
                List.of("SUBLIMATION", "UV", "DTF"), false, true);

        user("SharkBuz Admin", "admin@sharkbuz.com", "Admin@123", EnumSet.of(Role.ADMIN, Role.SYSTEM_ADMIN), null);
        user("Catalogue Manager", "catalog@sharkbuz.com", "Catalog@123", EnumSet.of(Role.CATALOGUE_MANAGER), null);
        user("Operations Lead", "ops@sharkbuz.com", "Ops@12345",
                EnumSet.of(Role.PRODUCTION_MANAGER, Role.QC_OPERATOR, Role.ARTWORK_OPERATOR), null);
        user("Support Agent", "support@sharkbuz.com", "Support@123", EnumSet.of(Role.SUPPORT_AGENT), null);
        user("Finance Operator", "finance@sharkbuz.com", "Finance@123", EnumSet.of(Role.FINANCE_OPERATOR), null);
        user("PrintHub Partner", "partner@printhub.test", "Partner@123", EnumSet.of(Role.PRINT_PARTNER), primary.getId());
        User demo = user("Demo Customer", "demo@sharkbuz.com", "Demo@1234", EnumSet.of(Role.CUSTOMER), null);
        demo.setMobile("9876543210");
        Address a = new Address();
        a.setUserId(demo.getId());
        a.setName("Demo Customer");
        a.setPhone("9876543210");
        a.setLine1("42, MG Road");
        a.setLine2("Near Metro Station");
        a.setCity("Bengaluru");
        a.setState("Karnataka");
        a.setPostalCode("560001");
        a.setDefault(true);
        addresses.save(a);
    }

    private Partner partner(String name, String code, String city, List<String> caps, boolean primary, boolean fallback) {
        Partner p = new Partner();
        p.setName(name);
        p.setCode(code);
        p.setCity(city);
        p.setContactEmail("ops@" + code + ".test");
        p.setCapabilitiesJson(Json.write(caps));
        p.setCredentialsRef("secret://partners/" + code);
        p.setPrimaryPartner(primary);
        p.setFallbackPartner(fallback);
        return partners.save(p);
    }

    private User user(String name, String email, String password, Set<Role> roles, UUID partnerId) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setPasswordHash(encoder.encode(password));
        u.setRoles(EnumSet.copyOf(roles));
        u.setTermsAcceptedAt(Instant.now());
        u.setEmailVerified(true);
        u.setPartnerId(partnerId);
        return users.save(u);
    }

    // ------------------------------------------------------------------ pricing

    private void seedPricing() {
        pricing.publish(new SettingsRequest(new BigDecimal("999"), new BigDecimal("79"), new BigDecimal("99"),
                new BigDecimal("49"), new BigDecimal("20"), 3, 5, 2,
                List.of(new QuantityBand(10, new BigDecimal("5")), new QuantityBand(25, new BigDecimal("10")),
                        new QuantityBand(50, new BigDecimal("15")), new QuantityBand(100, new BigDecimal("20"))),
                Instant.now().minus(1, ChronoUnit.MINUTES)));
        pricing.savePromotion(null, new PromotionRequest("WELCOME10", "10% off your first custom order (max ₹200)",
                Promotion.DiscountType.PERCENT, new BigDecimal("10"), new BigDecimal("299"), new BigDecimal("200"),
                null, null, null, true));
        pricing.savePromotion(null, new PromotionRequest("SHARK100", "Flat ₹100 off orders above ₹999",
                Promotion.DiscountType.FLAT, new BigDecimal("100"), new BigDecimal("999"), null, null, null, 1000, true));
    }

    // ------------------------------------------------------------------ categories (whiteboard)

    private void seedCategories() {
        category("Apparel", "apparel", "T-shirts, hoodies, polos and bottom wear printed your way.", "shirt", 1);
        category("Drinkware & Accessories", "drinkware-accessories", "Mugs, bottles, caps, mobile covers and mouse pads.", "mug", 2);
        category("Bags", "bags", "Tote, laptop, trolley and baby bags with your design.", "bag", 3);
        category("Events & Marketing", "events-marketing", "Flags, visiting cards, pamphlets, flex boards and banners.", "megaphone", 4);
        category("Wedding & Personal", "wedding-personal", "Wedding cards, photo albums, photo prints and calendars.", "heart", 5);
        category("Office & Stationery", "office-stationery", "Notebooks, diaries, labels, stickers, stamps and certificates.", "notebook", 6);
        category("Packaging & Décor", "packaging-decor", "Custom packaging for food & apparel, and wallpaper.", "box", 7);
    }

    private void category(String name, String slug, String desc, String icon, int order) {
        CategoryView v = catalogue.saveCategory(null, new CategoryUpsert(null, name, slug, desc, icon, order, true));
        cat.put(slug, v.id());
    }

    // ------------------------------------------------------------------ products

    private static final List<Value> TEE_COLORS = List.of(
            c("white", "White", "#FFFFFF"), c("black", "Black", "#141414"), c("navy", "Navy Blue", "#1F2A44"),
            c("heather-grey", "Heather Grey", "#B9BCC2"), c("red", "Red", "#C8102E"), c("royal-blue", "Royal Blue", "#2756C8"),
            c("bottle-green", "Bottle Green", "#1E5631"), c("mustard", "Mustard", "#E1AD01"),
            c("lavender", "Lavender", "#B9A6D9"), c("maroon", "Maroon", "#6B1E2C"));

    private static final List<Value> ADULT_SIZES = List.of(v("XS", "XS", 0), v("S", "S", 0), v("M", "M", 0),
            v("L", "L", 0), v("XL", "XL", 0), v("XXL", "XXL", 50), v("3XL", "3XL", 80));

    private void seedProducts() {
        // ---------------- Apparel (launch family) ----------------
        product("Classic Crew Neck T-Shirt", "classic-crew-neck-t-shirt", "apparel", "TSHIRT", "tshirt",
                Product.Status.ACTIVE, "299", "499", "5", "6109", true, "Bestseller",
                "Our everyday essential - soft, breathable cotton you can make completely yours.",
                "The SharkBuz Classic Crew is the perfect canvas for your ideas. Pre-shrunk, bio-washed cotton keeps its shape " +
                        "and colour, while the regular fit flatters everyone. Add a photo, your brand logo or a witty line of text - " +
                        "we'll pick the best print finish automatically.",
                List.of("Pre-shrunk, bio-washed cotton", "Front and back print areas", "Ships in 3-5 working days",
                        "Machine washable - print lasts 50+ washes"),
                List.of(opt("color", "Colour", "SWATCH", true, TEE_COLORS), opt("size", "Size", "CHIPS", true, ADULT_SIZES),
                        opt("fabric", "Fabric", "SELECT", false, List.of(
                                new Value("cotton-180", "100% Cotton · 180 GSM", BigDecimal.ZERO, null, "Light & breathable everyday cotton"),
                                new Value("biowash-200", "Bio-washed Cotton · 200 GSM", new BigDecimal("60"), null, "Heavier, ultra-soft premium hand-feel"),
                                new Value("polycotton-dry", "Poly-Cotton Dri-Fit", new BigDecimal("40"), null, "Moisture-wicking for sports & events"))),
                        opt("fit", "Fit", "CHIPS", false, List.of(v("regular", "Regular", 0), v("slim", "Slim", 0)))),
                teeAreas(), teeMethods());

        product("Oversized Drop-Shoulder Tee", "oversized-drop-shoulder-tee", "apparel", "TSHIRT", "tshirt",
                Product.Status.ACTIVE, "449", "699", "5", "6109", true, "Trending",
                "Relaxed streetwear silhouette in heavyweight 240 GSM cotton.",
                "A boxy, drop-shoulder fit that's made for big back prints and bold statements. Heavyweight 240 GSM combed " +
                        "cotton gives it that premium streetwear drape.",
                List.of("Heavyweight 240 GSM combed cotton", "Extra-large back print area", "Unisex relaxed fit"),
                List.of(opt("color", "Colour", "SWATCH", true, List.of(TEE_COLORS.get(0), TEE_COLORS.get(1),
                                TEE_COLORS.get(3), TEE_COLORS.get(7), TEE_COLORS.get(8), c("sage", "Sage Green", "#9CAF88"))),
                        opt("size", "Size", "CHIPS", true, List.of(v("S", "S", 0), v("M", "M", 0), v("L", "L", 0),
                                v("XL", "XL", 0), v("XXL", "XXL", 60))),
                        opt("quality", "Quality", "CHIPS", false, List.of(
                                new Value("standard", "Standard", BigDecimal.ZERO, null, "240 GSM combed cotton"),
                                new Value("premium", "Premium Heavy 280 GSM", new BigDecimal("120"), null, "Thicker, structured drape")))),
                List.of(area("FRONT", "Front", "front", 300, 380, .29, .22, .42, .50),
                        area("BACK", "Back", "back", 330, 420, .27, .18, .46, .58)),
                teeMethods());

        product("Premium Polo T-Shirt", "premium-polo-t-shirt", "apparel", "POLO", "polo",
                Product.Status.ACTIVE, "549", "849", "5", "6105", true, "Corporate favourite",
                "Smart pique polo - perfect for teams, events and uniforms.",
                "Breathable cotton pique with a ribbed collar and two-button placket. Add your logo on the chest - embroidery gives " +
                        "the most premium look for corporate wear.",
                List.of("220 GSM cotton pique", "Ideal for logos & uniforms", "Embroidery or print finish"),
                List.of(opt("color", "Colour", "SWATCH", true, List.of(TEE_COLORS.get(0), TEE_COLORS.get(1), TEE_COLORS.get(2),
                                TEE_COLORS.get(4), TEE_COLORS.get(5), TEE_COLORS.get(6))),
                        opt("size", "Size", "CHIPS", true, ADULT_SIZES.subList(1, 7))),
                List.of(area("LEFT_CHEST", "Left chest", "front", 100, 100, .56, .27, .16, .16),
                        area("BACK", "Back", "back", 280, 300, .30, .22, .40, .42)),
                List.of(pm("EMBROIDERY", 1, "180", "0", "0", 1, 6, false, true, 5, 5),
                        pm("DTF", 2, "140", "20", "0", 1, null, true, true, 3, 4)));

        product("Pullover Hoodie", "pullover-hoodie", "apparel", "HOODIE", "hoodie",
                Product.Status.ACTIVE, "899", "1299", "12", "6110", true, "Winter pick",
                "Cosy fleece-lined hoodie with kangaroo pocket.",
                "A 320 GSM brushed-fleece hoodie with a lined hood and kangaroo pocket. Your design on the front and back, " +
                        "made to keep you warm all season.",
                List.of("320 GSM brushed fleece", "Lined hood & kangaroo pocket", "Front & back print"),
                List.of(opt("color", "Colour", "SWATCH", true, List.of(TEE_COLORS.get(1), TEE_COLORS.get(2), TEE_COLORS.get(3),
                                TEE_COLORS.get(9), TEE_COLORS.get(6))),
                        opt("size", "Size", "CHIPS", true, List.of(v("S", "S", 0), v("M", "M", 0), v("L", "L", 0),
                                v("XL", "XL", 0), v("XXL", "XXL", 80)))),
                List.of(area("FRONT", "Front", "front", 280, 220, .31, .30, .38, .26),
                        area("BACK", "Back", "back", 300, 380, .29, .22, .42, .50)),
                List.of(pm("DTF", 1, "190", "20", "0", 1, null, true, true, 3, 4),
                        pm("EMBROIDERY", 2, "260", "0", "0", 1, 6, false, true, 5, 5),
                        pm("SCREEN", 3, "70", "0", "1500", 20, 4, false, true, 6, 5)));

        product("Kids Round Neck Tee", "kids-round-neck-tee", "apparel", "TSHIRT", "tshirt",
                Product.Status.ACTIVE, "249", "399", "5", "6109", false, null,
                "Soft, skin-friendly cotton tee for little ones.",
                "Super-soft combed cotton that's gentle on young skin, with a tag-free neck. Perfect for birthdays and family events.",
                List.of("Skin-friendly combed cotton", "Tag-free comfort", "Ages 2-14"),
                List.of(opt("color", "Colour", "SWATCH", true, List.of(TEE_COLORS.get(0), TEE_COLORS.get(4), TEE_COLORS.get(5),
                                TEE_COLORS.get(7), TEE_COLORS.get(8))),
                        opt("size", "Age", "CHIPS", true, List.of(v("2-4Y", "2-4 Y", 0), v("5-7Y", "5-7 Y", 0),
                                v("8-10Y", "8-10 Y", 20), v("11-14Y", "11-14 Y", 30)))),
                List.of(area("FRONT", "Front", "front", 220, 260, .31, .25, .38, .44)),
                List.of(pm("DTG", 1, "140", "25", "0", 1, null, true, false, 3, 4),
                        pm("DTF", 2, "155", "20", "0", 1, null, true, true, 3, 4)));

        simple("Joggers / Lower", "custom-joggers", "apparel", "BOTTOMWEAR", "jogger", "799",
                "Comfort-fit joggers with custom leg print.");
        simple("Custom Shorts", "custom-shorts", "apparel", "BOTTOMWEAR", "shorts", "549",
                "Lightweight shorts for sports teams & everyday wear.");

        // ---------------- Drinkware & accessories ----------------
        product("Ceramic Coffee Mug · 330 ml", "ceramic-coffee-mug", "drinkware-accessories", "MUG", "mug",
                Product.Status.ACTIVE, "249", "399", "12", "6912", true, "Gift idea",
                "Glossy ceramic mug with edge-to-edge wrap-around print.",
                "Dishwasher- and microwave-safe AAA ceramic with a glossy finish. Our wrap-around print keeps your photos and " +
                        "messages vibrant for years.",
                List.of("330 ml AAA ceramic", "Dishwasher & microwave safe", "Full wrap-around print"),
                List.of(opt("color", "Inner colour", "SWATCH", true, List.of(c("white", "White", "#FFFFFF"),
                        c("black-inner", "Black inside", "#141414"), c("red-inner", "Red inside", "#C8102E"),
                        c("blue-inner", "Blue inside", "#2756C8")))),
                List.of(area("WRAP", "Wrap-around", "front", 200, 85, .18, .26, .54, .46)),
                List.of(pm("SUBLIMATION", 1, "60", "0", "0", 1, null, true, true, 2, 4)));

        product("Steel Water Bottle · 750 ml", "steel-water-bottle", "drinkware-accessories", "BOTTLE", "bottle",
                Product.Status.ACTIVE, "549", "799", "18", "7323", false, null,
                "Insulated stainless steel bottle with a crisp printed logo.",
                "Double-walled, vacuum-insulated stainless steel keeps drinks cold for 24 hours or hot for 12. " +
                        "A scratch-resistant UV print makes it yours.",
                List.of("Double-wall vacuum insulation", "Leak-proof lid", "Scratch-resistant print"),
                List.of(opt("color", "Colour", "SWATCH", true, List.of(c("silver", "Silver", "#C9CED6"),
                        c("matte-black", "Matte Black", "#1C1C1C"), c("ocean", "Ocean Blue", "#1F6FB2")))),
                List.of(area("FRONT", "Front", "front", 70, 140, .38, .34, .24, .40)),
                List.of(pm("UV", 1, "120", "20", "0", 1, null, true, true, 3, 4)));

        product("Classic Baseball Cap", "classic-baseball-cap", "drinkware-accessories", "CAP", "cap",
                Product.Status.ACTIVE, "349", "549", "12", "6505", true, null,
                "Six-panel cotton twill cap with adjustable strap.",
                "Structured six-panel cap in cotton twill with a curved brim and adjustable back strap. Add an embroidered logo " +
                        "for a premium look.",
                List.of("Cotton twill, structured front", "Adjustable back strap", "Embroidery or print"),
                List.of(opt("color", "Colour", "SWATCH", true, List.of(c("black", "Black", "#141414"), c("navy", "Navy", "#1F2A44"),
                        c("white", "White", "#FFFFFF"), c("red", "Red", "#C8102E"), c("khaki", "Khaki", "#C3B091")))),
                List.of(area("FRONT", "Front panel", "front", 100, 55, .34, .30, .32, .18)),
                List.of(pm("EMBROIDERY", 1, "150", "0", "0", 1, 6, false, true, 5, 5),
                        pm("DTF", 2, "110", "15", "0", 1, null, true, true, 3, 4)));

        product("Custom Mouse Pad", "custom-mouse-pad", "drinkware-accessories", "MOUSEPAD", "mousepad",
                Product.Status.ACTIVE, "199", "349", "18", "4016", false, null,
                "Anti-slip rubber base with full-colour fabric top.",
                "A smooth fabric top with stitched edges and an anti-slip rubber base. Perfect for photos, artwork and branding.",
                List.of("Anti-slip natural rubber base", "Stitched edges", "Full-bleed print"),
                List.of(opt("size", "Size", "CHIPS", true, List.of(v("standard", "Standard 24×20 cm", 0),
                        v("xl", "XL Desk 80×30 cm", 350)))),
                List.of(area("TOP", "Top surface", "front", 240, 200, .12, .18, .76, .64)),
                List.of(pm("SUBLIMATION", 1, "50", "0", "0", 1, null, true, true, 2, 4)));

        simple("Mobile Cover", "custom-mobile-cover", "drinkware-accessories", "PHONECASE", "phonecase", "299",
                "Hard-shell covers for popular phone models.");

        // ---------------- Bags ----------------
        product("Canvas Tote Bag", "canvas-tote-bag", "bags", "BAG", "tote",
                Product.Status.ACTIVE, "299", "449", "5", "4202", true, "Eco-friendly",
                "Sturdy 10 oz cotton canvas tote - reusable and stylish.",
                "Heavy 10 oz natural cotton canvas with reinforced handles. A sustainable everyday bag and a perfect event giveaway.",
                List.of("10 oz natural cotton canvas", "Reinforced long handles", "Great for events & gifting"),
                List.of(opt("color", "Colour", "SWATCH", true, List.of(c("natural", "Natural", "#EFE6D2"), c("black", "Black", "#141414"),
                        c("navy", "Navy", "#1F2A44")))),
                List.of(area("FRONT", "Front", "front", 280, 300, .27, .40, .46, .44)),
                List.of(pm("DTF", 1, "140", "20", "0", 1, null, true, true, 3, 4),
                        pm("SCREEN", 2, "50", "0", "1200", 20, 3, false, true, 6, 5)));
        simple("Laptop Bag", "custom-laptop-bag", "bags", "BAG", "laptopbag", "1199", "Padded laptop bag with your logo.");
        simple("Trolley Bag", "custom-trolley-bag", "bags", "BAG", "trolley", "2999", "Cabin trolley with printed panel.");
        simple("Baby Bag", "custom-baby-bag", "bags", "BAG", "babybag", "999", "Diaper bag personalised with baby's name.");

        // ---------------- Events & marketing ----------------
        simple("Visiting Cards", "visiting-cards", "events-marketing", "CARD", "card", "199", "Premium 350 GSM cards - 100 pcs.");
        simple("Flex Banner (All Sizes)", "flex-banner", "events-marketing", "BANNER", "banner", "349", "Weather-proof flex for shops & events.");
        simple("Campaign & Shop Banners", "shop-banners", "events-marketing", "BANNER", "banner", "499", "Large format banners for campaigns.");
        simple("Custom Flags", "custom-flags", "events-marketing", "FLAG", "flag", "399", "Printed flags for events and rallies.");
        simple("Pamphlets & Flyers", "pamphlets", "events-marketing", "PAMPHLET", "card", "599", "Glossy flyers - 500 pcs.");

        // ---------------- Wedding & personal ----------------
        simple("Wedding Invitation Cards", "wedding-cards", "wedding-personal", "CARD", "card", "49", "Elegant invitations, per card.");
        simple("Photo Album", "photo-album", "wedding-personal", "ALBUM", "album", "1499", "Lay-flat premium photo book.");
        simple("Archival Photo Prints", "photo-prints", "wedding-personal", "PHOTO", "photo", "29", "Museum-grade archival prints.");
        simple("Personalised Calendar", "custom-calendar", "wedding-personal", "CALENDAR", "calendar", "349", "12-month wall or desk calendar.");

        // ---------------- Office & stationery ----------------
        simple("Notebooks & Diaries", "notebooks-diaries", "office-stationery", "NOTEBOOK", "notebook", "249", "Custom cover A5 notebooks.");
        simple("Custom Stickers", "custom-stickers", "office-stationery", "STICKER", "sticker", "149", "Die-cut vinyl stickers.");
        simple("Product Labels", "product-labels", "office-stationery", "LABEL", "sticker", "199", "Roll labels for your products.");
        simple("Key Stickers & Tab Print", "key-stickers", "office-stationery", "STICKER", "sticker", "99", "Keyboard and tab stickers.");
        simple("Rubber Stamp", "rubber-stamp", "office-stationery", "STAMP", "stamp", "299", "Self-inking custom stamps.");
        simple("Certificate & Document Print", "certificate-print", "office-stationery", "DOCUMENT", "card", "39", "Premium certificate printing.");

        // ---------------- Packaging & décor ----------------
        simple("Food Packaging", "food-packaging", "packaging-decor", "PACKAGING", "box", "9", "Branded boxes & pouches for food.");
        simple("Apparel Packaging", "apparel-packaging", "packaging-decor", "PACKAGING", "box", "15", "Branded mailers for shirts.");
        simple("Custom Wallpaper", "custom-wallpaper", "packaging-decor", "WALLPAPER", "wallpaper", "89", "Per sq. ft. printed wallpaper.");
    }

    // ------------------------------------------------------------------ helpers

    private void product(String name, String slug, String category, String type, String mockup, Product.Status status,
                         String price, String mrp, String tax, String hsn, boolean featured, String badge, String shortDesc,
                         String desc, List<String> highlights, List<OptionUpsert> options, List<PrintAreaUpsert> areas,
                         List<ProductMethodUpsert> methodsList) {
        String defaultColor = options.stream().filter(o -> "color".equals(o.code())).findFirst()
                .map(o -> o.values().get(0).hex()).orElse("#FFFFFF");
        catalogue.saveProduct(null, new ProductUpsert(cat.get(category), name, slug, shortDesc, desc, type, status,
                new BigDecimal(price), new BigDecimal(mrp), new BigDecimal(tax), hsn, featured, true, badge, mockup,
                defaultColor, 4, 1, 500, highlights, options, areas, methodsList));
    }

    /** Whiteboard catalogue items that are configured but not launched yet (SRS 15 recommendation). */
    private void simple(String name, String slug, String category, String type, String mockup, String price, String shortDesc) {
        catalogue.saveProduct(null, new ProductUpsert(cat.get(category), name, slug, shortDesc,
                shortDesc + " This product family is being onboarded with our print partners and will launch soon.",
                type, Product.Status.COMING_SOON, new BigDecimal(price), null, new BigDecimal("18"), null,
                false, true, "Coming soon", mockup, "#FFFFFF", 5, 1, 1000, List.of(),
                List.of(opt("size", "Option", "CHIPS", true, List.of(v("standard", "Standard", 0)))), List.of(), List.of()));
    }

    private static OptionUpsert opt(String code, String name, String display, boolean defining, List<Value> values) {
        return new OptionUpsert(code, name, display, defining, values);
    }

    private static Value c(String value, String label, String hex) {
        return new Value(value, label, BigDecimal.ZERO, hex, null);
    }

    private static Value v(String value, String label, int delta) {
        return new Value(value, label, BigDecimal.valueOf(delta), null, null);
    }

    private static PrintAreaUpsert area(String code, String name, String view, int w, int h, double x, double y, double bw, double bh) {
        return new PrintAreaUpsert(code, name, view, w, h, x, y, bw, bh, 5, 150);
    }

    private static List<PrintAreaUpsert> teeAreas() {
        return List.of(area("FRONT", "Front", "front", 280, 350, .30, .24, .40, .46),
                area("BACK", "Back", "back", 300, 380, .29, .20, .42, .52));
    }

    private static List<ProductMethodUpsert> teeMethods() {
        return List.of(pm("DTG", 1, "160", "25", "0", 1, null, true, false, 3, 4),
                pm("DTF", 2, "175", "20", "0", 1, null, true, true, 3, 4),
                pm("SCREEN", 3, "60", "0", "1200", 20, 4, false, true, 6, 5),
                pm("PUFF", 4, "220", "0", "0", 1, 2, false, true, 5, 5));
    }

    private static ProductMethodUpsert pm(String code, int priority, String price, String photo, String setup, int minQty,
                                          Integer maxColors, boolean photoOk, boolean darkOk, int lead, int quality) {
        return new ProductMethodUpsert(code, priority, new BigDecimal(price), new BigDecimal(photo), new BigDecimal(setup),
                minQty, 10000, maxColors, photoOk, darkOk, lead, quality, null, true);
    }
}
