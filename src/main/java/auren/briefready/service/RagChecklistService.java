package auren.briefready.service;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class RagChecklistService {

    private static final Map<String, List<String>> CHECKLISTS = Map.of(
            "E-commerce", List.of(
                    "Target audience & product catalog size",
                    "Payment gateway integration (Stripe, Razorpay, COD)",
                    "Shipping, taxes & order tracking rules",
                    "Pages / screens required (home, product, cart, checkout, admin)",
                    "Budget range",
                    "Launch deadline",
                    "Content owner (product photos, descriptions, copy)",
                    "Number of design/code revisions included",
                    "Hosting, domain & maintenance ownership"
            ),
            "Mobile App", List.of(
                    "Platforms required (iOS, Android, or both / cross-platform)",
                    "Core user flows & key features (MVP scope)",
                    "Authentication & user roles",
                    "Backend / API / third-party integrations",
                    "App Store / Play Store publishing responsibility",
                    "Budget range",
                    "Launch deadline",
                    "Content & design assets owner",
                    "Number of revisions & post-launch support"
            ),
            "Website", List.of(
                    "Primary goal of the website (leads, portfolio, info, booking)",
                    "Pages required (Home, About, Services, Contact, etc.)",
                    "Design style / reference sites",
                    "Forms, CMS, or third-party integrations",
                    "Budget range",
                    "Launch deadline",
                    "Content owner (text, images, logo)",
                    "Number of design revisions included",
                    "Hosting, domain & SEO requirements"
            ),
            "General", List.of(
                    "Core goal & success criteria",
                    "Deliverables & scope boundaries",
                    "Key features / integrations",
                    "Budget range",
                    "Target deadline",
                    "Content / assets owner",
                    "Number of revisions included"
            )
    );

    public String detectProjectType(String text) {
        String lower = text.toLowerCase();

        if (containsAny(lower, "e-commerce", "ecommerce", "online store", "shop", "cart", "checkout", "payment", "products", "razorpay", "stripe")) {
            return "E-commerce";
        }
        if (containsAny(lower, "mobile app", "android", "ios", "flutter", "react native", "play store", "app store", "apk")) {
            return "Mobile App";
        }
        if (containsAny(lower, "website", "site", "landing page", "web app", "portfolio", "blog", "webpage", "pages")) {
            return "Website";
        }
        return "General";
    }

    public List<String> getChecklist(String projectType) {
        return CHECKLISTS.getOrDefault(projectType, CHECKLISTS.get("General"));
    }

    private boolean containsAny(String text, String... keywords) {
        for (String k : keywords) {
            if (text.contains(k)) {
                return true;
            }
        }
        return false;
    }
}