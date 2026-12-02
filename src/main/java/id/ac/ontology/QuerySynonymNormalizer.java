package id.ac.ontology;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Normalizes Indonesian academic synonyms and abbreviations for both
 * rule-based Natural Language Search and Global Entity Search.
 */
public final class QuerySynonymNormalizer {

    private static final List<ReplacementRule> NL_RULES = List.of(
            // Polite/filler prefixes in questions
            new ReplacementRule("(?i)^(?:tolong\\s+)?(?:tampilkan|berikan|carikan|lihat|sebutkan|apa\\s+saja|siapa\\s+saja)\\s+(?:daftar\\s+)?", "daftar "),
            new ReplacementRule("(?i)^list\\s+", "daftar "),
            new ReplacementRule("(?i)\\b(?:tampilkan|lihat)\\s+semua\\b", "semua"),

            // Course synonyms
            new ReplacementRule("(?i)\\b(?:mata\\s+kuliah|matakuliah|matkul|mk)\\b", "mata kuliah"),

            // Teaching / lecturing synonyms (active & passive)
            new ReplacementRule("(?i)\\b(?:mengajarkan|mengajar|membawakan|memberikan\\s+kuliah)\\b", "mengampu"),
            new ReplacementRule("(?i)\\b(?:diajarkan|diajar|dibawakan)\\b", "diampu"),
            new ReplacementRule("(?i)\\bpengajar\\b", "dosen"),

            // Student synonyms
            new ReplacementRule("(?i)\\b(?:mhs|peserta\\s+didik|anak\\s+didik)\\b", "mahasiswa"),

            // Thesis synonyms
            new ReplacementRule("(?i)\\b(?:skripsi|ta)\\b", "tugas akhir"),

            // Academic advisor synonyms
            new ReplacementRule("(?i)\\b(?:dosen\\s+wali|pembimbing\\s+wali|dosen\\s+pa)\\b", "pembimbing akademik"),

            // Advising / examining
            new ReplacementRule("(?i)\\b(?:mendampingi|mengasuh)\\b", "membimbing"),
            new ReplacementRule("(?i)\\b(?:pendamping)\\b", "pembimbing"),

            // Expertise synonyms
            new ReplacementRule("(?i)\\b(?:kepakaran|spesialisasi|fokus\\s+keahlian|bidang\\s+ilmu|minat\\s+riset)\\b", "bidang keahlian"),

            // Study results / grades
            new ReplacementRule("(?i)\\b(?:khs|transkrip|rekam\\s+nilai|kartu\\s+hasil\\s+studi)\\b", "hasil studi"),

            // Enrollment / taking courses
            new ReplacementRule("(?i)\\b(?:menempuh|mengikuti)\\b", "mengambil"),
            new ReplacementRule("(?i)\\b(?:ditempuh|diikuti)\\b", "diambil"),

            // Schedule synonyms
            new ReplacementRule("(?i)\\b(?:skedul|jadwal\\s+perkuliahan|waktu\\s+kuliah|jam\\s+kuliah)\\b", "jadwal"),

            // Count synonyms
            new ReplacementRule("(?i)\\b(?:banyaknya|total)\\b", "jumlah"),

            // Competency & prerequisite synonyms
            new ReplacementRule("(?i)\\b(?:capaian\\s+pembelajaran|cpl|kemampuan)\\b", "kompetensi"),
            new ReplacementRule("(?i)\\bsyarat\\s+(?:mata\\s+kuliah|dari|untuk)\\b", "prasyarat untuk"),

            // Room synonyms in schedule/list phrases
            new ReplacementRule("(?i)\\b(?:ruang\\s+kelas|ruang)\\b", "ruangan")
    );

    private static final Map<String, List<String>> ENTITY_SYNONYMS = new LinkedHashMap<>();

    static {
        ENTITY_SYNONYMS.put("pengajar", List.of("dosen"));
        ENTITY_SYNONYMS.put("pendidik", List.of("dosen"));
        ENTITY_SYNONYMS.put("mengajar", List.of("mengampu", "dosen"));
        ENTITY_SYNONYMS.put("mengampu", List.of("mengajar", "dosen"));
        ENTITY_SYNONYMS.put("matkul", List.of("mata kuliah"));
        ENTITY_SYNONYMS.put("mk", List.of("mata kuliah"));
        ENTITY_SYNONYMS.put("mhs", List.of("mahasiswa"));
        ENTITY_SYNONYMS.put("skripsi", List.of("tugas akhir"));
        ENTITY_SYNONYMS.put("ta", List.of("tugas akhir"));
        ENTITY_SYNONYMS.put("lab", List.of("laboratorium"));
        ENTITY_SYNONYMS.put("kepakaran", List.of("bidang keahlian"));
        ENTITY_SYNONYMS.put("spesialisasi", List.of("bidang keahlian"));
        ENTITY_SYNONYMS.put("khs", List.of("hasil studi"));
        ENTITY_SYNONYMS.put("transkrip", List.of("hasil studi"));
        ENTITY_SYNONYMS.put("gd", List.of("gedung"));
        ENTITY_SYNONYMS.put("ruang", List.of("ruangan"));
        ENTITY_SYNONYMS.put("prodi", List.of("program studi"));
        ENTITY_SYNONYMS.put("fak", List.of("fakultas"));
        ENTITY_SYNONYMS.put("univ", List.of("universitas"));
        ENTITY_SYNONYMS.put("sertifikat", List.of("sertifikasi"));
        ENTITY_SYNONYMS.put("cpl", List.of("kompetensi"));
        ENTITY_SYNONYMS.put("syarat", List.of("prasyarat"));
        ENTITY_SYNONYMS.put("skedul", List.of("jadwal"));
    }

    private QuerySynonymNormalizer() {
    }

    /**
     * Canonicalizes an Indonesian natural-language question by mapping synonyms
     * to the canonical vocabulary used in OntologyService's rule-based patterns.
     */
    public static String normalizeNaturalQuestion(String question) {
        if (question == null || question.isBlank()) {
            return "";
        }
        String result = question.trim().replaceAll("[?!.]+$", "").replaceAll("\\s+", " ");
        for (ReplacementRule rule : NL_RULES) {
            Matcher m = rule.pattern.matcher(result);
            if (m.find()) {
                result = m.replaceAll(rule.replacement).replaceAll("\\s+", " ").trim();
            }
        }
        // Clean up accidental double "daftar daftar", "daftar semua", or "siapa daftar"
        result = result.replaceAll("(?i)\\bdaftar\\s+daftar\\b", "daftar");
        result = result.replaceAll("(?i)\\bdaftar\\s+semua\\b", "daftar");
        result = result.replaceAll("(?i)^daftar\\s+(siapa|apa)\\s+", "$1 ");
        return result;
    }

    /**
     * Expands a keyword query into synonym variants for Global Entity Search.
     * Returns an empty list if no synonym expansion applies.
     */
    public static List<String> expandEntityQuery(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String lower = query.trim().toLowerCase(Locale.ROOT);
        String[] tokens = lower.split("\\s+");
        boolean changed = false;

        Set<String> variants = new LinkedHashSet<>();
        List<String> replacedTokens = new ArrayList<>();
        for (String token : tokens) {
            List<String> syns = ENTITY_SYNONYMS.get(token);
            if (syns != null && !syns.isEmpty()) {
                replacedTokens.add(syns.get(0));
                changed = true;
            } else {
                replacedTokens.add(token);
            }
        }
        if (changed) {
            variants.add(String.join(" ", replacedTokens));
        }

        // Also generate single-token synonym variants when query has 1-2 words
        if (tokens.length == 1 && ENTITY_SYNONYMS.containsKey(tokens[0])) {
            variants.addAll(ENTITY_SYNONYMS.get(tokens[0]));
        }

        variants.remove(lower);
        return new ArrayList<>(variants);
    }

    private record ReplacementRule(Pattern pattern, String replacement) {
        ReplacementRule(String regex, String replacement) {
            this(Pattern.compile(regex), replacement);
        }
    }
}
