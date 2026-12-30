package auren.briefready.service;

import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class RagChecklistService {

    public String detectProjectType(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return "General";
        }

        // Remove negated clauses like "Do NOT include a blog, login system, or payment gateway."
        String cleaned = rawText.toLowerCase()
                .replaceAll("\\b(do not include|don't include|no need for|exclude|without)\\b[^.!?;]*", " ");

        // Check Mobile App BEFORE E-commerce so "mobile app ... Razorpay" stays Mobile App
        if (containsAny(cleaned, "mobile app", "android", "ios", "react native", "flutter", "play store", "app store")) {
            return "Mobile App";
        }

        if (containsAny(cleaned, "e-commerce", "ecommerce", "online store", "shop", "shopping cart", "checkout", "razorpay", "stripe", "product catalog")) {
            return "E-commerce";
        }

        if (containsAny(cleaned, "website", "web app", "landing page", "portfolio", "site", "saas")) {
            return "Website";
        }

        return "General";
    }

    public List<String> getChecklist(String projectType) {
        return switch (projectType) {
            case "E-commerce" -> List.of(
                    "Target audience & product catalog size",
                    "Payment gateway integration (Stripe, Razorpay, COD)",
                    "Shipping, taxes & order tracking rules",
                    "Pages / screens required (home, product, cart, checkout, admin)",
                    "Budget range",
                    "Launch deadline",
                    "Content owner (product photos, descriptions, copy)",
                    "Number of design/code revisions included",
                    "Hosting, domain & maintenance ownership"
            );
            case "Mobile App" -> List.of(
                    "Platforms required (iOS, Android, or both / cross-platform)",
                    "Core user flows & key features (MVP scope)",
                    "Authentication & user roles",
                    "Backend / API / third-party integrations",
                    "App Store / Play Store publishing responsibility",
                    "Budget range",
                    "Launch deadline",
                    "Content & design assets owner",
                    "Number of revisions & post-launch support"
            );
            case "Website" -> List.of(
                    "Primary goal of the website (leads, portfolio, info, booking)",
                    "Pages required (Home, About, Services, Contact, etc.)",
                    "Design style / reference sites",
                    "Forms, CMS, or third-party integrations",
                    "Budget range",
                    "Launch deadline",
                    "Content owner (text, images, logo)",
                    "Number of design revisions included",
                    "Hosting, domain & SEO requirements"
            );
            default -> List.of(
                    "Core goal & success criteria",
                    "Deliverables & scope boundaries",
                    "Key features / integrations",
                    "Budget range",
                    "Target deadline",
                    "Content / assets owner",
                    "Number of revisions included"
            );
        };
    }

    private boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}