package id.ac.ontology;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SearchController {
    private final OntologyService ontologyService;

    public SearchController(OntologyService ontologyService) {
        this.ontologyService = ontologyService;
    }

    @GetMapping("/api/search")
    public Map<String, Object> search(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String type,
            @RequestParam(defaultValue = "50") int limit) {
        long started = System.nanoTime();
        Map<String, Object> response = new LinkedHashMap<>();
        String keyword = q.trim();

        if (keyword.length() < 2) {
            response.put("keyword", keyword);
            response.put("searchType", "entity");
            response.put("count", 0);
            response.put("results", List.of());
            response.put("message", "Masukkan minimal 2 karakter untuk mencari.");
            return response;
        }

        // Natural-language patterns are evaluated against the classes and properties in the loaded ontology.
        if (looksLikeNaturalQuestion(keyword)) {
            try {
                Map<String, Object> natural = ontologyService.naturalLanguageSearch(keyword);
                if (!"Pertanyaan belum dikenali".equals(natural.get("title"))) {
                    natural.put("keyword", keyword);
                    natural.put("durationMs", (System.nanoTime() - started) / 1_000_000.0);
                    return natural;
                }
            } catch (IllegalArgumentException ex) {
                response.put("keyword", keyword);
                response.put("searchType", "natural-language");
                response.put("count", 0);
                response.put("results", List.of());
                response.put("message", ex.getMessage());
                response.put("durationMs", (System.nanoTime() - started) / 1_000_000.0);
                return response;
            }
        }

        response.put("keyword", keyword);
        List<Map<String, Object>> entityResults = ontologyService.searchEntities(keyword, type, limit);
        if (!entityResults.isEmpty()) {
            response.put("searchType", "entity");
            response.put("count", entityResults.size());
            response.put("results", entityResults);
            response.put("durationMs", (System.nanoTime() - started) / 1_000_000.0);
            response.put("message", "Ditemukan " + entityResults.size() + " entitas yang relevan.");
            return response;
        }

        // Lowest-priority fallback: raw RDF triple match when no entity card matched
        List<Map<String, String>> tripleResults = ontologyService.search(keyword);
        response.put("searchType", "keyword");
        response.put("count", tripleResults.size());
        response.put("results", tripleResults);
        response.put("durationMs", (System.nanoTime() - started) / 1_000_000.0);
        response.put("message", tripleResults.isEmpty()
                ? "Tidak ada data yang cocok di dalam ontology."
                : "Ditemukan " + tripleResults.size() + " triple RDF yang cocok.");
        return response;
    }

    @GetMapping("/api/entity")
    public Map<String, Object> entityDetail(@RequestParam String uri) {
        if (uri == null || uri.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Parameter URI wajib diisi.");
        }
        Map<String, Object> entity = ontologyService.getEntityDetail(uri);
        if (entity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entitas dengan URI tersebut tidak ditemukan dalam ontology lokal.");
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("entity", entity);
        return response;
    }

    @GetMapping("/api/entity/relationships")
    public Map<String, Object> entityRelationships(@RequestParam String uri) {
        if (uri == null || uri.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Parameter URI wajib diisi.");
        }
        Map<String, Object> rels = ontologyService.getEntityRelationships(uri);
        if (rels == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entitas dengan URI tersebut tidak ditemukan dalam ontology lokal.");
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.putAll(rels);
        return response;
    }

    private boolean looksLikeNaturalQuestion(String q) {
        String s = QuerySynonymNormalizer.normalizeNaturalQuestion(q).toLowerCase(java.util.Locale.ROOT);
        return s.contains("mata kuliah") || s.contains("matakuliah") || s.contains("matkul")
                || s.startsWith("siapa ") || s.startsWith("profil ") || s.startsWith("info ")
                || s.startsWith("dosen yang") || s.startsWith("dosen mana") || s.startsWith("dosen pengampu")
                || (s.startsWith("dosen") && (s.contains("mengampu") || s.contains("mengajar")))
                || s.contains("pembimbing akademik") || s.startsWith("mahasiswa yang")
                || s.startsWith("mahasiswa bimbingan")
                || s.contains("mengambil mata kuliah") || s.contains("mengikuti mata kuliah")
                || s.contains("mengambil kelas") || s.contains("mengikuti kelas")
                || s.startsWith("kelas yang") || s.startsWith("kode ")
                || s.startsWith("hasil studi") || s.startsWith("nilai mahasiswa")
                || s.startsWith("daftar ") || s.startsWith("semua ")
                || s.equals("dosen di informatika") || s.equals("mahasiswa di informatika")
                || s.equals("kelas yang diselenggarakan") || s.equals("program studi apa saja")
                || s.contains("prasyarat") || s.contains("kompetensi") || s.contains("bidang keahlian") || s.startsWith("keahlian ")
                || s.contains("jadwal") || s.contains("hari ") || s.contains("di ruangan") || s.contains("menggunakan ruangan")
                || s.contains("jumlah mahasiswa") || s.startsWith("berapa mahasiswa")
                || s.contains("angkatan") || s.contains("status mahasiswa") || s.contains("tugas akhir")
                || s.contains("pembimbing") || s.contains("penguji") || s.startsWith("kelas untuk")
                || s.startsWith("penyelenggaraan untuk") || s.contains("berapa sks");
    }

    @PostMapping("/api/sparql")
    public Map<String, Object> sparql(@RequestBody Map<String, String> request) {
        String query = request == null ? null : request.get("query");
        if (query == null || query.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Query SPARQL tidak boleh kosong.");
        }
        if (query.length() > 20000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Query terlalu panjang (maksimal 20.000 karakter).");
        }
        try {
            return ontologyService.executeSparql(query);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        } catch (org.apache.jena.query.QueryParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sintaks SPARQL tidak valid: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Query gagal dijalankan: " + e.getMessage(), e);
        }
    }


    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> handleApiError(ResponseStatusException exception) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("success", false);
        error.put("message", exception.getReason() == null ? "Request tidak dapat diproses." : exception.getReason());
        return ResponseEntity.status(exception.getStatusCode()).body(error);
    }

    @GetMapping("/api/info")
    public Map<String, Object> info() {
        return ontologyService.getOntologyInfo();
    }
}
