package auren.briefready;

import auren.briefready.dto.BriefDto.ExtractedItem;
import auren.briefready.dto.BriefDto.RequirementStatus;
import auren.briefready.service.AntiHallucinationService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AntiHallucinationServiceTest {

    private final AntiHallucinationService service = new AntiHallucinationService();

    @Test
    void shouldDowngradeFakeQuoteAndKeepRealQuote() {
        String raw = "Need a website with 5 pages and budget Rs. 50,000.";

        ExtractedItem realItem = new ExtractedItem(
                "Budget", "Budget Rs. 50,000", RequirementStatus.CONFIRMED,
                "Rs. 50,000", false, "From client", null, null
        );
        ExtractedItem fakeItem = new ExtractedItem(
                "Payments", "Stripe integration", RequirementStatus.CONFIRMED,
                "use Stripe payments", false, "Hallucinated by SLM", null, null
        );

        List<ExtractedItem> result = service.verify(raw, List.of(realItem, fakeItem));

        // Real quote stays CONFIRMED with exact offsets
        assertEquals(RequirementStatus.CONFIRMED, result.get(0).status());
        assertTrue(result.get(0).quoteVerified());
        assertNotNull(result.get(0).startIndex());
        assertNotNull(result.get(0).endIndex());

        // Fake quote is downgraded to UNCLEAR
        assertEquals(RequirementStatus.UNCLEAR, result.get(1).status());
        assertFalse(result.get(1).quoteVerified());
        assertNull(result.get(1).startIndex());
    }
}