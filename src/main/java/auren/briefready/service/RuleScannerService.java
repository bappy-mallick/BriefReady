package auren.briefready.service;

import auren.briefready.dto.BriefDto.RuleFlag;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class RuleScannerService {

    private static final Pattern VAGUE_WORDS = Pattern.compile(
            "\\b(modern|simple|clean|minimal|asap|quickly|urgent|soon|fast|nice|cool|professional|scalable|flexible|cheap|affordable|etc\\.?|stuff|things|basic|premium|user[- ]friendly|similar to)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern BUDGET_PATTERN = Pattern.compile(
            "(?:₹|rs\\.?|inr|\\$|usd|€|eur)\\s?\\d(?:[\\d,]*\\d)?(?:\\.\\d{1,2})?(?:\\s?(?:k|l|lakh|lakhs|cr|crore)\\b)?|\\b\\d(?:[\\d,]*\\d)?(?:\\.\\d{1,2})?\\s?(?:k|lakh|lakhs|cr|crore|dollars|rupees|inr|usd)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern DATE_PATTERN = Pattern.compile(
            "\\b(?:\\d{1,2}[/-]\\d{1,2}(?:[/-]\\d{2,4})?|\\d{1,2}\\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*(?:\\s+\\d{2,4})?|next\\s+(?:week|month|monday|tuesday|wednesday|thursday|friday|saturday|sunday)|within\\s+\\d+\\s+(?:days?|weeks?|months?)|in\\s+\\d+\\s+(?:days?|weeks?|months?))\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern COUNT_PATTERN = Pattern.compile(
            "\\b\\d+\\s+(?:pages?|screens?|revisions?|products?|users?|features?|sections?|integrations?|apps?)\\b",
            Pattern.CASE_INSENSITIVE
    );

    public List<RuleFlag> scan(String text) {
        List<RuleFlag> flags = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        extractMatches(text, VAGUE_WORDS, "VAGUE_WORD",
                "Subjective or unmeasurable phrasing - needs clarification.", flags, seen);
        extractMatches(text, BUDGET_PATTERN, "BUDGET_DETECTED",
                "Possible budget figure mentioned.", flags, seen);
        extractMatches(text, DATE_PATTERN, "DATE_DETECTED",
                "Possible deadline or timeline mentioned.", flags, seen);
        extractMatches(text, COUNT_PATTERN, "COUNT_DETECTED",
                "Specific quantity mentioned.", flags, seen);

        return flags;
    }

    private void extractMatches(String text, Pattern pattern, String type, String note,
                                List<RuleFlag> flags, Set<String> seen) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String match = matcher.group().trim().replaceAll("[,.;:]+$", "");
            String key = type + ":" + match.toLowerCase();
            if (!match.isBlank() && seen.add(key)) {
                flags.add(new RuleFlag(type, match, note));
            }
        }
    }
}