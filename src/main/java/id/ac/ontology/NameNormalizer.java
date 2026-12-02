package id.ac.ontology;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Utility for normalizing Indonesian academic names, honorifics (sapaan),
 * and academic titles without mutating the underlying RDF ontology data.
 */
public final class NameNormalizer {

    private static final Pattern LEADING_SAPAAN = Pattern.compile(
            "(?i)^(?:bapak|pak|ibu|bu|dosen|king|tuan|sir|mr|mrs)\\s+"
    );

    private static final Pattern TITLE_TOKEN = Pattern.compile(
            "(?i)^(?:"
                    + "prof|dr|ir|drs|dra|h|hj|kh|"
                    + "s\\.?t|s\\.?kom|s\\.?si|s\\.?pd|s\\.?e|s\\.?h|s\\.?sos|s\\.?stat|s\\.?mat|s\\.?ip|s\\.?psi|s\\.?hum|"
                    + "m\\.?t|m\\.?kom|m\\.?eng|m\\.?m|m\\.?si|m\\.?sc|m\\.?cs|m\\.?pd|m\\.?ba|m\\.?hum|m\\.?a|m\\.?stat|"
                    + "ph\\.?d|d\\.?sc|ipm|asean|eng|dipl|ing"
                    + ")$"
    );

    private static final Set<String> COMPOUND_TITLES = Set.of(
            "s t", "s kom", "s si", "s pd", "s e", "s h", "s sos", "s stat", "s mat",
            "m t", "m kom", "m eng", "m m", "m si", "m sc", "m cs", "m pd", "m ba",
            "ph d", "asean eng"
    );

    private NameNormalizer() {
    }

    /**
     * Strips leading honorifics such as Pak, Bapak, Bu, Ibu, or Dosen.
     * Only removes whole-word honorifics at the start of a query so personal names
     * like "Budi" or "Ibnu" are never corrupted.
     */
    public static String stripSapaan(String input) {
        if (input == null) {
            return "";
        }
        String current = input.trim().replaceAll("\\s+", " ");
        // Strip repeated leading honorifics, e.g. "Bapak Dosen Eka Indarto"
        while (true) {
            String next = LEADING_SAPAAN.matcher(current).replaceFirst("").trim();
            if (next.equals(current) || next.isEmpty()) {
                break;
            }
            current = next;
        }
        return current;
    }

    /**
     * Normalizes a person or entity name for matching by stripping honorifics (if query),
     * removing punctuation, and removing academic titles while keeping core name tokens.
     */
    public static String normalizeQuery(String query) {
        return normalizeName(stripSapaan(query));
    }

    /**
     * Normalizes a stored entity name by removing academic titles and punctuation.
     */
    public static String normalizeName(String rawName) {
        if (rawName == null) {
            return "";
        }
        // Replace underscores and punctuation with spaces, keep alphanumeric and spaces
        String cleaned = rawName.toLowerCase(Locale.ROOT)
                .replace('_', ' ')
                .replaceAll("[,;/()\\[\\]]", " ")
                .replaceAll("\\.", " ")
                .replaceAll("\\s+", " ")
                .trim();

        if (cleaned.isEmpty()) {
            return "";
        }

        // Remove compound dotless titles like "s kom", "m eng", "ph d"
        for (String compound : COMPOUND_TITLES) {
            cleaned = cleaned.replaceAll("(?i)\\b" + Pattern.quote(compound) + "\\b", " ");
        }

        String[] parts = cleaned.split("\\s+");
        List<String> kept = new ArrayList<>();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (TITLE_TOKEN.matcher(part).matches()) {
                continue;
            }
            kept.add(part);
        }

        String result = String.join(" ", kept).trim();
        // Fallback if everything was stripped (unlikely, e.g. a title-only search)
        return result.isEmpty() ? rawName.toLowerCase(Locale.ROOT).trim() : result;
    }

    public static List<String> tokenize(String normalized) {
        if (normalized == null || normalized.isBlank()) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        for (String token : normalized.trim().split("\\s+")) {
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    public static String compactAlnum(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("[^\\p{Alnum}]", "").toLowerCase(Locale.ROOT);
    }

    private static final Pattern CLASS_PREFIX_CODE = Pattern.compile("^\\d+\\s+");
    private static final Pattern CLASS_SUFFIX_SEMESTER = Pattern.compile("(?i)\\s+-\\s+(?:ganjil|genap)\\s+\\d{4}/\\d{4}$");
    private static final Pattern CLASS_WORD_KELAS = Pattern.compile("(?i)\\s+kelas\\s+(?=[A-Za-z0-9-]+$)");

    /**
     * Shortens PenyelenggaraanMataKuliah display names from
     * "100210092 Bela Negara dan Widya Mwat Yasa kelas IF-A - Ganjil 2026/2027"
     * to "Bela Negara dan Widya Mwat Yasa IF-A".
     */
    public static String formatClassDisplayName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return rawName;
        }
        String withoutPrefix = CLASS_PREFIX_CODE.matcher(rawName.trim()).replaceFirst("");
        String withoutSemester = CLASS_SUFFIX_SEMESTER.matcher(withoutPrefix).replaceFirst("").trim();
        String cleaned = CLASS_WORD_KELAS.matcher(withoutSemester).replaceFirst(" ").trim();
        return cleaned.isEmpty() ? rawName : cleaned;
    }

    /**
     * Converts camelCase or PascalCase RDF local names into readable labels.
     * Example: "memilikiBidangKeahlian" -> "Memiliki Bidang Keahlian"
     */
    public static String humanizeLocalName(String localName) {
        if (localName == null || localName.isBlank()) {
            return "";
        }
        String spaced = localName
                .replace('_', ' ')
                .replaceAll("([a-z0-9])([A-Z])", "$1 $2")
                .replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2")
                .replaceAll("\\s+", " ")
                .trim();
        if (spaced.isEmpty()) {
            return localName;
        }
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
