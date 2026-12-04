package id.ac.ontology;

import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.query.Query;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ResultSet;
import org.apache.jena.rdf.model.Literal;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.rdf.model.StmtIterator;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;

@Service
public class OntologyService {
    private Model model;
    private OntologyIndex ontologyIndex;

    @PostConstruct
    public void loadOntology() {
        model = ModelFactory.createDefaultModel();
        try (InputStream input = new ClassPathResource(
                "ontology/ontologi-prodi-informatika.rdf").getInputStream()) {
            RDFDataMgr.read(model, input, Lang.RDFXML);
            ontologyIndex = new OntologyIndex(model);
            System.out.println("Ontology berhasil dimuat. Jumlah triple: " + model.size()
                    + ", individuals: " + ontologyIndex.getIndividualCount());
        } catch (Exception e) {
            throw new IllegalStateException("Gagal membaca file ontology RDF/OWL.", e);
        }
    }

    public long getTripleCount() {
        return model == null ? 0 : model.size();
    }

    public Map<String, Object> getOntologyInfo() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ontology", "Ontology Program Studi Informatika");
        info.put("tripleCount", getTripleCount());
        info.put("technology", "Apache Jena + SPARQL");
        if (ontologyIndex != null) {
            info.put("classCount", ontologyIndex.getClassCount());
            info.put("individualCount", ontologyIndex.getIndividualCount());
            info.put("objectPropertyCount", ontologyIndex.getObjectPropertyCount());
            info.put("datatypePropertyCount", ontologyIndex.getDatatypePropertyCount());
            info.put("entityTypes", ontologyIndex.getEntityTypes());
        }
        return info;
    }

    public List<Map<String, Object>> searchEntities(String keyword, String typeFilter, int limit) {
        if (ontologyIndex == null || keyword == null || keyword.isBlank()) {
            return List.of();
        }
        int effectiveLimit = Math.min(Math.max(limit, 1), 100);
        List<OntologyIndex.SearchHit> hits = ontologyIndex.searchEntities(keyword, typeFilter, effectiveLimit);
        List<Map<String, Object>> results = new ArrayList<>();
        for (OntologyIndex.SearchHit hit : hits) {
            results.add(toEntityCardMap(hit.entry, hit.score, hit.matchReason));
        }
        return results;
    }

    private Map<String, Object> toEntityCardMap(OntologyIndex.EntityEntry entry, int score, String matchReason) {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("uri", entry.uri);
        card.put("localName", entry.localName);
        card.put("name", entry.name);
        card.put("type", entry.primaryType);
        card.put("typeLabel", entry.primaryTypeLabel);
        card.put("subtitle", entry.subtitle);
        card.put("properties", entry.cardProperties);
        card.put("relationCount", entry.relationCount);
        card.put("relevanceScore", score);
        if (matchReason != null) {
            card.put("matchReason", matchReason);
        }
        if ("Dosen".equals(entry.primaryType)) {
            String photoUrl = resolveLecturerPhotoUrl(entry.localName, entry.normalizedName);
            if (photoUrl != null) {
                card.put("photoUrl", photoUrl);
            }
        }
        return card;
    }

    /**
     * Resolves an optional lecturer photo from static/images/dosen/ using either
     * the URI localName (e.g. Dosen_Eka_Indarto_S_T_M_M_M_Eng.jpg) or the normalized
     * name slug (e.g. eka-indarto.jpg). Returns null if no photo file exists yet.
     */
    public String resolveLecturerPhotoUrl(String localName, String normalizedName) {
        if ((localName == null || localName.isBlank()) && (normalizedName == null || normalizedName.isBlank())) {
            return null;
        }
        List<String> baseNames = new ArrayList<>();
        if (localName != null && !localName.isBlank()) {
            baseNames.add(localName);
        }
        if (normalizedName != null && !normalizedName.isBlank()) {
            String dashSlug = normalizedName.trim().replaceAll("\\s+", "-");
            String underSlug = normalizedName.trim().replaceAll("\\s+", "_");
            if (!dashSlug.isBlank()) baseNames.add(dashSlug);
            if (!underSlug.isBlank() && !underSlug.equals(dashSlug)) baseNames.add(underSlug);
        }
        String[] exts = {".jpg", ".jpeg", ".png", ".webp"};
        for (String base : baseNames) {
            for (String ext : exts) {
                String filename = base + ext;
                Path fsPath = Path.of("src/main/resources/static/images/dosen", filename);
                if (Files.isRegularFile(fsPath)) {
                    return "/images/dosen/" + filename;
                }
                ClassPathResource cp = new ClassPathResource("static/images/dosen/" + filename);
                if (cp.exists()) {
                    return "/images/dosen/" + filename;
                }
            }
        }
        return null;
    }

    public List<Map<String, String>> search(String keyword) {
        List<Map<String, String>> results = new ArrayList<>();

        String sparql = """
            SELECT DISTINCT ?s ?p ?o
            WHERE {
                ?s ?p ?o .
                FILTER(
                    CONTAINS(LCASE(STR(?s)), LCASE("%s")) ||
                    CONTAINS(LCASE(STR(?p)), LCASE("%s")) ||
                    CONTAINS(LCASE(STR(?o)), LCASE("%s"))
                )
            }
            LIMIT 100
            """.formatted(escapeSparqlString(keyword),
                    escapeSparqlString(keyword),
                    escapeSparqlString(keyword));

        Query query = QueryFactory.create(sparql);
        try (QueryExecution execution = QueryExecutionFactory.create(query, model)) {
            ResultSet resultSet = execution.execSelect();
            while (resultSet.hasNext()) {
                QuerySolution solution = resultSet.nextSolution();
                Map<String, String> row = new LinkedHashMap<>();
                row.put("subject", displayNode(solution.get("s")));
                row.put("predicate", displayNode(solution.get("p")));
                row.put("object", displayNode(solution.get("o")));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, String>> searchCoursesTaughtBy(String lecturerName) {
        String lecturerUri = findEntityUri("Dosen", lecturerName);
        if (lecturerUri == null) {
            return List.of();
        }
        String sparql = """
            PREFIX : <http://example.org/ontologi-informatika#>
            PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
            SELECT DISTINCT ?course ?courseName ?courseCode
            WHERE {
                VALUES ?lecturer { <%s> }
                { ?lecturer :mengampuMataKuliah ?course . }
                UNION
                { ?lecturer :mengampu ?class . ?class :diselenggarakanUntuk ?course . }
                ?course a :MataKuliah ; :nama ?courseName .
                OPTIONAL { ?course :kodeMataKuliah ?courseCode . }
            }
            ORDER BY LCASE(STR(?courseName))
            """.formatted(lecturerUri);

        List<Map<String, String>> results = new ArrayList<>();
        Query query = QueryFactory.create(sparql);
        try (QueryExecution execution = QueryExecutionFactory.create(query, model)) {
            ResultSet resultSet = execution.execSelect();
            while (resultSet.hasNext()) {
                QuerySolution solution = resultSet.nextSolution();
                Map<String, String> row = new LinkedHashMap<>();
                row.put("courseName", solution.getLiteral("courseName").getString());
                row.put("name", solution.getLiteral("courseName").getString());
                row.put("courseCode", solution.contains("courseCode") ? solution.getLiteral("courseCode").getString() : "");
                row.put("code", row.get("courseCode"));
                String courseUri = solution.getResource("course").getURI();
                row.put("courseUri", courseUri);
                row.put("uri", courseUri);
                results.add(row);
            }
        }
        return results;
    }


    /** Natural-language search for common academic questions supported by this ontology. */
    public Map<String, Object> naturalLanguageSearch(String question) {
        String q = QuerySynonymNormalizer.normalizeNaturalQuestion(question);
        String lower = q.toLowerCase(java.util.Locale.ROOT);
        String ns = "http://example.org/ontologi-informatika#";
        String sparql = null;
        String title = "Hasil pencarian";
        String type = "natural-language";

        java.util.regex.Matcher m;
        // Direct person/entity lookup: "Siapa Pak Eka?", "Siapa Eka Indarto?", "Profil ..."
        m = java.util.regex.Pattern.compile("(?i)^(?:siapa|profil|info)\\s+(.+)$").matcher(q);
        if (m.matches()
                && !lower.startsWith("siapa dosen")
                && !lower.startsWith("siapa saja")
                && !lower.startsWith("siapa pembimbing")
                && !lower.startsWith("siapa penguji")) {
            String target = m.group(1).trim();
            List<Map<String, Object>> entityMatches = searchEntities(target, null, 10);
            if (!entityMatches.isEmpty()) {
                Map<String, Object> directResponse = new LinkedHashMap<>();
                directResponse.put("searchType", type);
                directResponse.put("title", "Profil entitas: " + target);
                directResponse.put("count", entityMatches.size());
                directResponse.put("results", entityMatches);
                directResponse.put("message", "Ditemukan " + entityMatches.size() + " entitas yang cocok.");
                return directResponse;
            }
        }
        // Dosen -> mata kuliah (direct relation and class-mediated relation).
        m = java.util.regex.Pattern.compile("(?i)^(?:mata\\s*kuliah|matkul)\\s+(?:yang\\s+)?(?:diampu|diajar|diajarkan)\\s+(?:oleh\\s+)?(.+)$").matcher(q);
        if (m.matches()) {
            String uri = requireEntity("Dosen", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { { <"+uri+"> :mengampuMataKuliah ?item . } UNION { <"+uri+"> :mengampu ?kelas . ?kelas :diselenggarakanUntuk ?item . } ?item a :MataKuliah ; :nama ?name . OPTIONAL { ?item :kodeMataKuliah ?code } } ORDER BY LCASE(STR(?name))";
            title = "Mata kuliah yang diampu";
        }
        // Active voice: a named lecturer teaches courses.
        m = java.util.regex.Pattern.compile("(?i)^(?:dosen\\s+)?(.+?)\\s+(?:mengampu|mengajar)\\s+(?:mata\\s*kuliah|matkul)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("Dosen", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { { <"+uri+"> :mengampuMataKuliah ?item . } UNION { <"+uri+"> :mengampu ?kelas . ?kelas :diselenggarakanUntuk ?item . } ?item a :MataKuliah ; :nama ?name . OPTIONAL { ?item :kodeMataKuliah ?code } } ORDER BY LCASE(STR(?name))";
            title = "Mata kuliah yang diampu dosen";
        }
        // Active voice: a named lecturer teaches classes.
        m = java.util.regex.Pattern.compile("(?i)^(?:dosen\\s+)?(.+?)\\s+(?:mengampu|mengajar)\\s+kelas$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("Dosen", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { { <"+uri+"> :mengampu ?item . } UNION { ?item :diampuOleh <"+uri+"> . } ?item a :PenyelenggaraanMataKuliah ; :nama ?name . } ORDER BY LCASE(STR(?name))";
            title = "Kelas yang diampu dosen";
        }
        // Find lecturers teaching a named course.
        if (sparql == null && (lower.matches("^siapa\\s+dosen\\s+(?:mana\\s+)?(?:yang\\s+)?(?:mengampu|mengajar|pengampu)\\s+.+$")
                || lower.matches("^siapa\\s+dosen\\s+mata\\s+kuliah\\s+.+$")
                || lower.startsWith("dosen yang mengampu") || lower.startsWith("dosen pengampu") || lower.startsWith("dosen mana"))) {
            String term = q.replaceFirst("(?i)^(?:siapa\\s+)?dosen(?:\\s+mana)?(?:\\s+yang)?(?:\\s+(?:mengampu|mengajar|pengampu))?\\s+", "").replaceFirst("(?i)^mata\\s+kuliah\\s+", "");
            String uri = requireEntity("MataKuliah", term);
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { { ?item :mengampuMataKuliah <"+uri+"> . } UNION { ?item :mengampu ?kelas . ?kelas :diselenggarakanUntuk <"+uri+"> . } ?item a :Dosen ; :nama ?name . } ORDER BY LCASE(STR(?name))";
            title = "Dosen pengampu mata kuliah";
        }
        // All lecturers.
        if (sparql == null && (lower.matches("(siapa saja )?(daftar )?dosen( di informatika)?") || lower.equals("semua dosen"))) {
            sparql = listQuery(ns, "Dosen", ""); title = "Daftar dosen";
        }
        // All students.
        if (sparql == null && (lower.matches("(siapa saja )?(daftar )?mahasiswa( di informatika)?") || lower.equals("semua mahasiswa"))) {
            sparql = listQuery(ns, "Mahasiswa", "?item :nim ?code ."); title = "Daftar mahasiswa";
        }
        // All scheduled course classes.
        if (sparql == null && (lower.equals("daftar kelas") || lower.equals("semua kelas") || lower.equals("kelas yang diselenggarakan"))) {
            sparql = listQuery(ns, "PenyelenggaraanMataKuliah", ""); title = "Daftar kelas mata kuliah";
        }
        // All courses.
        if (sparql == null && (lower.matches("(apa saja )?(daftar )?mata\\s*kuliah( di informatika)?") || lower.equals("semua mata kuliah"))) {
            sparql = listQuery(ns, "MataKuliah", "?item :kodeMataKuliah ?code ."); title = "Daftar mata kuliah";
        }
        // Academic advisor for a student.
        m = java.util.regex.Pattern.compile("(?i)^(?:siapa\\s+)?(?:dosen\\s+)?(?:pembimbing\\s+akademik|dosen\\s+pembimbing\\s+akademik)(?:\\s+dari)?\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { <"+uri+"> :dosenPembimbingAkademik ?item . ?item a :Dosen ; :nama ?name . }";
            title = "Dosen pembimbing akademik";
        }
        // Students advised by a lecturer.
        m = java.util.regex.Pattern.compile("(?i)^(?:mahasiswa\\s+)?(?:yang\\s+)?(?:dibimbing|dibimbing\\s+akademik)\\s+(?:oleh\\s+)?(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("Dosen", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { { <"+uri+"> :membimbingAkademik ?item . } UNION { ?item :dosenPembimbingAkademik <"+uri+"> . } ?item a :Mahasiswa ; :nama ?name . OPTIONAL { ?item :nim ?code } } ORDER BY LCASE(STR(?name))";
            title = "Mahasiswa bimbingan dosen";
        }
        // Active voice: a named student takes courses/classes.
        m = java.util.regex.Pattern.compile("(?i)^(?:mahasiswa\\s+)?(.+?)\\s+(?:mengambil|mengikuti)\\s+(?:mata\\s*kuliah|matkul)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { ?hasil :hasilStudiDari <"+uri+"> ; :untukPenyelenggaraan ?kelas . ?kelas :diselenggarakanUntuk ?item . ?item a :MataKuliah ; :nama ?name . OPTIONAL { ?item :kodeMataKuliah ?code } } ORDER BY LCASE(STR(?name))";
            title = "Mata kuliah yang diambil mahasiswa";
        }
        // Active voice: a named student takes classes.
        m = java.util.regex.Pattern.compile("(?i)^(?:mahasiswa\\s+)?(.+?)\\s+(?:mengambil|mengikuti)\\s+kelas$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { ?hasil :hasilStudiDari <"+uri+"> ; :untukPenyelenggaraan ?item . ?item a :PenyelenggaraanMataKuliah ; :nama ?name . } ORDER BY LCASE(STR(?name))";
            title = "Kelas yang diambil mahasiswa";
        }
        // Courses taken by a student (passive voice).
        m = java.util.regex.Pattern.compile("(?i)^(?:mata\\s*kuliah|matkul)\\s+(?:yang\\s+)?(?:diambil|diikuti)\\s+(?:oleh\\s+)?(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { { <"+uri+"> :mengambilMataKuliah ?item . } UNION { ?hasil :hasilStudiDari <"+uri+"> ; :untukPenyelenggaraan ?kelas . ?kelas :diselenggarakanUntuk ?item . } ?item a :MataKuliah ; :nama ?name . OPTIONAL { ?item :kodeMataKuliah ?code } } ORDER BY LCASE(STR(?name))";
            title = "Mata kuliah yang diambil mahasiswa";
        }
        // Classes taken by a student.
        m = java.util.regex.Pattern.compile("(?i)^kelas\\s+(?:yang\\s+)?(?:diambil|diikuti)\\s+(?:oleh\\s+)?(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { { <"+uri+"> :mengambilKelas ?item . } UNION { ?hasil :hasilStudiDari <"+uri+"> ; :untukPenyelenggaraan ?item . } ?item a :PenyelenggaraanMataKuliah ; :nama ?name . } ORDER BY LCASE(STR(?name))";
            title = "Kelas yang diambil mahasiswa";
        }
        // Courses offered in a semester.
        m = java.util.regex.Pattern.compile("(?i)^(?:mata\\s*kuliah|matkul)\\s+(?:pada|di)\\s+semester\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String semesterTerm = m.group(1).trim();
            String semesterUri = findEntityUri("SemesterAkademik", semesterTerm);
            if (semesterUri == null) throw new IllegalArgumentException("Semester tidak ditemukan: " + semesterTerm);
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { ?kelas :padaSemester <"+semesterUri+"> ; :diselenggarakanUntuk ?item . ?item a :MataKuliah ; :nama ?name . OPTIONAL { ?item :kodeMataKuliah ?code } } ORDER BY LCASE(STR(?name))";
            title = "Mata kuliah pada semester";
        }
        // Classes run by a lecturer.
        m = java.util.regex.Pattern.compile("(?i)^kelas\\s+(?:yang\\s+)?(?:diampu|diajar|diajarkan)\\s+(?:oleh\\s+)?(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("Dosen", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { { <"+uri+"> :mengampu ?item . } UNION { ?item :diampuOleh <"+uri+"> . } ?item a :PenyelenggaraanMataKuliah ; :nama ?name . } ORDER BY LCASE(STR(?name))";
            title = "Kelas yang diampu dosen";
        }
        // Course code lookup.
        m = java.util.regex.Pattern.compile("(?i)^(?:apa\\s+)?kode\\s+(?:mata\\s*kuliah\\s+)?(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("MataKuliah", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { BIND(<"+uri+"> AS ?item) ?item :nama ?name ; :kodeMataKuliah ?code . }";
            title = "Kode mata kuliah";
        }
        // Study results / grades for a student.
        m = java.util.regex.Pattern.compile("(?i)^(?:hasil\\s+studi|nilai)\\s+(?:(?:dari|milik)\\s+)?(?:mahasiswa\\s+)?(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { <"+uri+"> :memilikiHasilStudi ?item . ?item a :HasilStudi ; :nama ?name . OPTIONAL { ?item :nilaiAngka ?code } } ORDER BY LCASE(STR(?name))";
            title = "Hasil studi mahasiswa";
        }

        // Additional ontology-backed questions: course structure and curriculum.
        m = java.util.regex.Pattern.compile("(?i)^(?:prasyarat|mata kuliah prasyarat)\\s+(?:dari|untuk)\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("MataKuliah", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { <"+uri+"> :memilikiPrasyaratLangsung ?item . ?item a :MataKuliah ; :nama ?name . OPTIONAL { ?item :kodeMataKuliah ?code } } ORDER BY LCASE(STR(?name))";
            title = "Mata kuliah prasyarat";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:mata\\s*kuliah|matkul)\\s+(?:yang\\s+)?(?:mendukung|memiliki)\\s+kompetensi\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String term = m.group(1).trim();
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { ?item a :MataKuliah ; :nama ?name ; :mendukungKompetensi ?competency . OPTIONAL { ?item :kodeMataKuliah ?code } ?competency :nama ?competencyName . FILTER(CONTAINS(LCASE(STR(?competencyName)), LCASE(\""+escapeSparqlString(term)+"\"))) } ORDER BY LCASE(STR(?name))";
            title = "Mata kuliah pendukung kompetensi";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:kelas|penyelenggaraan)\\s+(?:untuk|dari)\\s+(?:mata\\s*kuliah|matkul)\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("MataKuliah", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { ?item a :PenyelenggaraanMataKuliah ; :diselenggarakanUntuk <"+uri+"> ; :nama ?name . OPTIONAL { ?item :kodeKelas ?code } } ORDER BY LCASE(STR(?name))";
            title = "Kelas untuk mata kuliah";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:mata\\s*kuliah|matkul)\\s+(?:yang\\s+)?(?:memiliki|punya)\\s+berapa\\s+sks\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String uri = requireEntity("MataKuliah", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { BIND(<"+uri+"> AS ?item) ?item :nama ?name ; :jumlahSKS ?code . }";
            title = "Jumlah SKS mata kuliah";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:jadwal|kelas)\\s+(?:pada\\s+)?(?:jam|pukul)\\s+(\\d{1,2}:\\d{2})$").matcher(q);
        if (sparql == null && m.matches()) {
            String time = m.group(1).length() == 4 ? "0"+m.group(1) : m.group(1);
            sparql = scheduleQuery(ns, "?item :jamMulai ?start . FILTER(STR(?start) = \""+escapeSparqlString(time)+"\")");
            title = "Jadwal kuliah berdasarkan jam";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:jadwal|kelas)\\s+(?:pada\\s+)?(?:jam|pukul)\\s+(\\d{1,2}:\\d{2})$").matcher(q);
        if (sparql == null && m.matches()) {
            String time = m.group(1).length() == 4 ? "0"+m.group(1) : m.group(1);
            title = "Jadwal kuliah berdasarkan jam";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:jadwal|kelas)\\s+(?:yang\\s+)?(?:menggunakan|di)\\s+ruangan\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String term = m.group(1).trim();
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { ?item a :PenyelenggaraanMataKuliah ; :nama ?name ; :menggunakanRuangan ?room . ?room :kodeRuangan ?roomCode . FILTER(CONTAINS(LCASE(STR(?roomCode)), LCASE(\""+escapeSparqlString(term)+"\"))) OPTIONAL { ?item :kodeKelas ?code } } ORDER BY LCASE(STR(?name))";
            title = "Kelas berdasarkan ruangan";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:kelas|jadwal)\\s+(?:yang\\s+)?diampu\\s+(?:oleh\\s+)?(.+?)\\s+(?:pada|di)\\s+semester\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String lecturer = requireEntity("Dosen", m.group(1));
            String semester = findEntityUri("SemesterAkademik", m.group(2));
            if (semester == null) throw new IllegalArgumentException("Semester tidak ditemukan: " + m.group(2));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { <"+lecturer+"> :mengampu ?item . ?item a :PenyelenggaraanMataKuliah ; :nama ?name ; :padaSemester <"+semester+"> . OPTIONAL { ?item :kodeKelas ?code } } ORDER BY LCASE(STR(?name))";
            title = "Kelas dosen pada semester";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:mahasiswa\\s+)?(?:angkatan)\\s+(\\d{4})$").matcher(q);
        if (sparql == null && m.matches()) {
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { ?item a :Mahasiswa ; :nama ?name ; :angkatan ?code . FILTER(STR(?code) = \""+m.group(1)+"\") } ORDER BY LCASE(STR(?name))";
            title = "Mahasiswa berdasarkan angkatan";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:mahasiswa\\s+)?(?:dengan\\s+)?status\\s+mahasiswa\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String term = escapeSparqlString(m.group(1).trim());
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { ?item a :Mahasiswa ; :nama ?name ; :statusMahasiswa ?code . FILTER(CONTAINS(LCASE(STR(?code)), LCASE(\""+term+"\"))) } ORDER BY LCASE(STR(?name))";
            title = "Mahasiswa berdasarkan status";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:tugas akhir|judul tugas akhir)\\s+(?:dari|milik)\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String student = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { ?item a :TugasAkhir ; :ditulisOleh <"+student+"> ; :judulTugasAkhir ?name . } ORDER BY LCASE(STR(?name))";
            title = "Tugas akhir mahasiswa";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:siapa\\s+)?(?:dosen\\s+)?(?:pembimbing|pembimbing\\s+tugas\\s+akhir)\\s+(?:dari|untuk)\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String student = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { ?task a :TugasAkhir ; :ditulisOleh <"+student+"> ; :dibimbingOleh ?item . ?item a :Dosen ; :nama ?name . }";
            title = "Dosen pembimbing tugas akhir";
        }
        m = java.util.regex.Pattern.compile("(?i)^mahasiswa\\s+(?:yang\\s+)?(?:dibimbing|dibimbing\\s+tugas\\s+akhir)\\s+(?:oleh\\s+)?(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String lecturer = requireEntity("Dosen", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { ?task a :TugasAkhir ; :dibimbingOleh <"+lecturer+"> ; :ditulisOleh ?item . ?item a :Mahasiswa ; :nama ?name . OPTIONAL { ?item :nim ?code } } ORDER BY LCASE(STR(?name))";
            title = "Mahasiswa bimbingan tugas akhir";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:siapa\\s+)?(?:dosen\\s+)?(?:penguji|menguji)\\s+(?:tugas\\s+akhir)\\s+(?:dari|milik)\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String student = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { ?task a :TugasAkhir ; :ditulisOleh <"+student+"> ; :diujiOleh ?item . ?item a :Dosen ; :nama ?name . }";
            title = "Dosen penguji tugas akhir";
        }

        // Lecturer expertise / bidang keahlian (properties confirmed in the supplied RDF).
        m = java.util.regex.Pattern.compile("(?i)^(?:apa\\s+)?(?:bidang\\s+keahlian|keahlian)\\s+(?:dosen\\s+)?(?:dari|milik)?\\s*(.+)$").matcher(q);
        if (sparql == null && m.matches() && !lower.startsWith("daftar") && !lower.startsWith("semua")) {
            String lecturer = requireEntity("Dosen", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { <"+lecturer+"> :memilikiBidangKeahlian ?item . ?item :nama ?name . } ORDER BY LCASE(STR(?name))";
            title = "Bidang keahlian dosen";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:dosen\\s+)?(.+?)\\s+(?:memiliki|punya)\\s+bidang\\s+keahlian$").matcher(q);
        if (sparql == null && m.matches()) {
            String lecturer = requireEntity("Dosen", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { <"+lecturer+"> :memilikiBidangKeahlian ?item . ?item :nama ?name . } ORDER BY LCASE(STR(?name))";
            title = "Bidang keahlian dosen";
        }
        m = java.util.regex.Pattern.compile("(?i)^dosen\\s+(?:dengan\\s+)?bidang\\s+keahlian\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String term = escapeSparqlString(m.group(1).trim());
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { ?item a :Dosen ; :nama ?name ; :memilikiBidangKeahlian ?area . ?area :nama ?areaName . FILTER(CONTAINS(LCASE(STR(?areaName)), LCASE(\""+term+"\"))) } ORDER BY LCASE(STR(?name))";
            title = "Dosen berdasarkan bidang keahlian";
        }
        // Academic advisor / thesis advisor for a student: "Siapa dosen pembimbing mahasiswa X?"
        m = java.util.regex.Pattern.compile("(?i)^(?:siapa\\s+)?(?:dosen\\s+)?pembimbing\\s+(?:mahasiswa\\s+)?(.+)$").matcher(q);
        if (sparql == null && m.matches() && !lower.contains("tugas akhir")) {
            String student = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { { <"+student+"> :dosenPembimbingAkademik ?item . } UNION { ?ta a :TugasAkhir ; :ditulisOleh <"+student+"> ; :dibimbingOleh ?item . } ?item a :Dosen ; :nama ?name . }";
            title = "Dosen pembimbing mahasiswa";
        }
        // Students advised by a lecturer: "Siapa mahasiswa bimbingan Bu X?"
        m = java.util.regex.Pattern.compile("(?i)^(?:siapa\\s+)?mahasiswa\\s+bimbingan\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String lecturer = requireEntity("Dosen", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { { <"+lecturer+"> :membimbingAkademik ?item . } UNION { ?item :dosenPembimbingAkademik <"+lecturer+"> . } UNION { ?ta a :TugasAkhir ; :dibimbingOleh <"+lecturer+"> ; :ditulisOleh ?item . } ?item a :Mahasiswa ; :nama ?name . OPTIONAL { ?item :nim ?code } } ORDER BY LCASE(STR(?name))";
            title = "Mahasiswa bimbingan dosen";
        }
        // Thesis by student: "Tugas akhir mahasiswa X"
        m = java.util.regex.Pattern.compile("(?i)^(?:tugas\\s+akhir|judul\\s+tugas\\s+akhir)\\s+mahasiswa\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String student = requireEntity("Mahasiswa", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { ?item a :TugasAkhir ; :ditulisOleh <"+student+"> ; :judulTugasAkhir ?name . } ORDER BY LCASE(STR(?name))";
            title = "Tugas akhir mahasiswa";
        }
        // Reverse prerequisite lookup.
        m = java.util.regex.Pattern.compile("(?i)^(?:mata\\s*kuliah|matkul)\\s+(?:yang\\s+)?(?:mensyaratkan|menjadikan\\s+prasyarat)\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String course = requireEntity("MataKuliah", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { ?item a :MataKuliah ; :memilikiPrasyaratLangsung <"+course+"> ; :nama ?name . OPTIONAL { ?item :kodeMataKuliah ?code } } ORDER BY LCASE(STR(?name))";
            title = "Mata kuliah yang mensyaratkan mata kuliah ini";
        }
        // Competencies associated with a specific course.
        m = java.util.regex.Pattern.compile("(?i)^kompetensi\\s+(?:dari|untuk|yang\\s+didukung\\s+oleh)\\s+(?:mata\\s*kuliah|matkul)\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String course = requireEntity("MataKuliah", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name WHERE { <"+course+"> :mendukungKompetensi ?item . ?item :nama ?name . } ORDER BY LCASE(STR(?name))";
            title = "Kompetensi terkait mata kuliah";
        }
        // Schedule queries by course, lecturer, weekday, time, or room. The schedule is represented by
        // instances of PenyelenggaraanMataKuliah, not by the MataKuliah concept itself.
        m = java.util.regex.Pattern.compile("(?i)^(?:jadwal|jadwal\\s+kuliah|kelas)\\s+(?:mata\\s*kuliah|matkul)\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String course = requireEntity("MataKuliah", m.group(1));
            sparql = scheduleQuery(ns, "?item :diselenggarakanUntuk <"+course+"> .");
            title = "Jadwal mata kuliah";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:jadwal|jadwal\\s+kuliah|kelas)\\s+(?:mengajar\\s+)?(?:dosen\\s+)?(.+)$").matcher(q);
        if (sparql == null && m.matches() && !lower.contains("ruangan")) {
            String lecturer = findEntityUri("Dosen", m.group(1));
            if (lecturer != null) {
                sparql = scheduleQuery(ns, "?item :diampuOleh <"+lecturer+"> .");
                title = "Jadwal mengajar dosen";
            }
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:jadwal|kelas)\\s+(?:pada\\s+hari|hari)\\s+(senin|selasa|rabu|kamis|jumat|jum'at|sabtu|minggu)$").matcher(q);
        if (sparql == null && m.matches()) {
            String day = m.group(1).replace("'", "").toLowerCase(java.util.Locale.ROOT);
            sparql = scheduleQuery(ns, "?item :padaHari ?day . ?day :nama ?dayName . FILTER(LCASE(STR(?dayName)) = \""+escapeSparqlString(day)+"\")");
            title = "Jadwal kuliah berdasarkan hari";
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:jadwal|kelas)\\s+(?:di|pada)\\s+ruangan\\s+(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String room = escapeSparqlString(m.group(1).trim());
            sparql = scheduleQuery(ns, "?item :menggunakanRuangan ?room . ?room :kodeRuangan ?roomCode . FILTER(CONTAINS(LCASE(STR(?roomCode)), LCASE(\""+room+"\")))");
            title = "Jadwal berdasarkan ruangan";
        }
        // Enrollment is derived from HasilStudi records; there is no explicit participant-count property.
        m = java.util.regex.Pattern.compile("(?i)^(?:berapa\\s+(?:jumlah\\s+)?mahasiswa|jumlah\\s+mahasiswa)\\s+(?:di|dalam|pada)\\s+(?:kelas\\s+)?(.+)$").matcher(q);
        if (sparql == null && m.matches()) {
            String classUri = requireEntity("PenyelenggaraanMataKuliah", m.group(1));
            sparql = "PREFIX : <"+ns+"> SELECT (COUNT(DISTINCT ?student) AS ?jumlahMahasiswa) WHERE { ?hasil a :HasilStudi ; :untukPenyelenggaraan <"+classUri+"> ; :hasilStudiDari ?student . }";
            title = "Jumlah mahasiswa dalam kelas";
        }
        // General entity lists.
        if (sparql == null && (lower.equals("daftar semester") || lower.equals("semua semester"))) {
            sparql = listQuery(ns, "SemesterAkademik", ""); title = "Daftar semester akademik";
        }
        if (sparql == null && (lower.equals("daftar program studi") || lower.equals("program studi apa saja"))) {
            sparql = listQuery(ns, "ProgramStudi", ""); title = "Daftar program studi";
        }
        if (sparql == null && (lower.equals("daftar bidang keahlian") || lower.equals("semua bidang keahlian"))) {
            sparql = listQuery(ns, "BidangKeahlian", ""); title = "Daftar bidang keahlian";
        }
        if (sparql == null && (lower.equals("daftar tugas akhir") || lower.equals("semua tugas akhir"))) {
            sparql = listQuery(ns, "TugasAkhir", ""); title = "Daftar tugas akhir";
        }
        if (sparql == null && (lower.equals("daftar laboratorium") || lower.equals("semua laboratorium"))) {
            sparql = listQuery(ns, "Laboratorium", "?item :kodeRuangan ?code ."); title = "Daftar laboratorium";
        }
        if (sparql == null && (lower.equals("daftar ruangan") || lower.equals("semua ruangan"))) {
            sparql = listQuery(ns, "RuangKelas", "?item :kodeRuangan ?code ."); title = "Daftar ruang kelas";
        }

        if (sparql == null) {
            Map<String,Object> unsupported = new LinkedHashMap<>();
            unsupported.put("searchType", type); unsupported.put("title", "Pertanyaan belum dikenali");
            unsupported.put("count", 0); unsupported.put("results", List.of());
            unsupported.put("message", "Pola pertanyaan ini belum didukung. Coba salah satu contoh pencarian yang tersedia.");
            return unsupported;
        }
        List<Map<String,Object>> rows = executeNaturalQuery(sparql);
        Map<String,Object> response = new LinkedHashMap<>();
        response.put("searchType", type); response.put("title", title); response.put("count", rows.size()); response.put("results", rows);
        response.put("message", rows.isEmpty() ? "Tidak ditemukan data yang sesuai di ontology." : "Ditemukan " + rows.size() + " hasil.");
        return response;
    }

    private String scheduleQuery(String ns, String condition) {
        return "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code ?courseName ?lecturerName ?dayName ?start ?end ?roomCode WHERE { ?item a :PenyelenggaraanMataKuliah ; :nama ?name . "+condition+" OPTIONAL { ?item :kodeKelas ?code } OPTIONAL { ?item :diselenggarakanUntuk ?course . ?course :nama ?courseName } OPTIONAL { ?item :diampuOleh ?lecturer . ?lecturer :nama ?lecturerName } OPTIONAL { ?item :padaHari ?day . ?day :nama ?dayName } OPTIONAL { ?item :jamMulai ?start } OPTIONAL { ?item :jamSelesai ?end } OPTIONAL { ?item :menggunakanRuangan ?room . ?room :kodeRuangan ?roomCode } } ORDER BY ?dayName ?start";
    }

    private String listQuery(String ns, String className, String extra) {
        return "PREFIX : <"+ns+"> SELECT DISTINCT ?item ?name ?code WHERE { ?item a :"+className+" ; :nama ?name . "+(extra == null || extra.isBlank() ? "" : "OPTIONAL { "+extra+" }")+" } ORDER BY LCASE(STR(?name))";
    }

    private String requireEntity(String className, String term) {
        String uri = findEntityUri(className, term);
        if (uri == null) throw new IllegalArgumentException("Entitas " + term + " tidak ditemukan sebagai " + className + " di ontology.");
        return uri;
    }

    private String findEntityUri(String className, String term) {
        if (ontologyIndex != null) {
            String indexed = ontologyIndex.findBestEntityUri(className, term);
            if (indexed != null) {
                return indexed;
            }
        }
        String wanted = term.trim().replaceAll("(?i)^dosen\\s*(?=\\d)", "DosenContoh")
                .replaceAll("(?i)^mahasiswa\\s*(?=\\d)", "MahasiswaContoh").replaceAll("\\s+", " ");
        String compact = wanted.replaceAll("[^\\p{Alnum}]", "").toLowerCase(java.util.Locale.ROOT);
        String sparql = "PREFIX : <http://example.org/ontologi-informatika#> PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#> SELECT DISTINCT ?s ?name WHERE { ?s a :"+className+" . OPTIONAL { ?s :nama ?name } OPTIONAL { ?s rdfs:label ?label } FILTER(CONTAINS(LCASE(REPLACE(STR(?s), '^.*[#/]', '')), '"+escapeSparqlString(compact)+"') || CONTAINS(LCASE(STR(?name)), '"+escapeSparqlString(term.toLowerCase(java.util.Locale.ROOT))+"') || CONTAINS(LCASE(STR(?label)), '"+escapeSparqlString(term.toLowerCase(java.util.Locale.ROOT))+"')) } LIMIT 20";
        Query query = QueryFactory.create(sparql);
        try (QueryExecution execution = QueryExecutionFactory.create(query, model)) {
            ResultSet rs = execution.execSelect();
            String first = null;
            while (rs.hasNext()) {
                QuerySolution sol = rs.nextSolution(); String candidate = sol.getResource("s").getURI();
                String local = candidate.substring(candidate.lastIndexOf('#')+1).replaceAll("[^\\p{Alnum}]", "").toLowerCase(java.util.Locale.ROOT);
                if (local.equals(compact) || (sol.contains("name") && sol.getLiteral("name").getString().equalsIgnoreCase(term.trim()))) return candidate;
                if (first == null) first = candidate;
            }
            return first;
        }
    }

    private List<Map<String,Object>> executeNaturalQuery(String sparql) {
        List<Map<String,Object>> rows = new ArrayList<>();
        Query query = QueryFactory.create(sparql);
        try (QueryExecution execution = QueryExecutionFactory.create(query, model)) {
            ResultSet rs = execution.execSelect();
            while (rs.hasNext()) {
                QuerySolution sol = rs.nextSolution(); Map<String,Object> row = new LinkedHashMap<>();
                for (String variable : rs.getResultVars()) {
                    RDFNode value = sol.get(variable);
                    if (value != null) {
                        if (value.isLiteral()) {
                            Literal lit = value.asLiteral();
                            String dtLocal = lit.getDatatypeURI() != null ? OntologyIndex.extractLocalName(lit.getDatatypeURI()) : "";
                            String formatted = IndonesianDateTimeFormatter.formatLiteral(lit.getString(), dtLocal, variable);
                            String lang = lit.getLanguage();
                            row.put(variable, lang == null || lang.isBlank() ? formatted : formatted + " [" + lang + "]");
                        } else {
                            row.put(variable, displayNode(value));
                        }
                    }
                }
                if (sol.contains("item") && sol.get("item").isURIResource()) {
                    String uri = sol.getResource("item").getURI();
                    row.put("uri", uri);
                    OntologyIndex.EntityEntry entry = ontologyIndex != null ? ontologyIndex.getByUri(uri) : null;
                    if (entry != null) {
                        row.put("type", entry.primaryType);
                        row.put("typeLabel", entry.primaryTypeLabel);
                        row.put("subtitle", entry.subtitle);
                        row.put("properties", entry.cardProperties);
                        row.put("relationCount", entry.relationCount);
                        if ("Dosen".equals(entry.primaryType)) {
                            String photoUrl = resolveLecturerPhotoUrl(entry.localName, entry.normalizedName);
                            if (photoUrl != null) {
                                row.put("photoUrl", photoUrl);
                            }
                        }
                    }
                }
                if (sol.contains("name") && sol.get("name").isLiteral()) {
                    String rawName = sol.getLiteral("name").getString();
                    row.put("name", "PenyelenggaraanMataKuliah".equals(row.get("type"))
                            ? NameNormalizer.formatClassDisplayName(rawName)
                            : rawName);
                }
                rows.add(row);
            }
        }
        return rows;
    }

    public Map<String, Object> executeSparql(String sparql) {
        long started = System.nanoTime();
        // SERVICE dapat mengakses endpoint eksternal; endpoint ini hanya untuk ontology lokal.
        if (sparql.matches("(?is).*\\bSERVICE\\b.*")) {
            throw new IllegalArgumentException("Klausa SERVICE tidak diperbolehkan. Query hanya dapat membaca ontology lokal.");
        }
        Query query = QueryFactory.create(sparql);
        if (!query.isSelectType() && !query.isAskType()) {
            throw new IllegalArgumentException("Hanya query SPARQL SELECT dan ASK yang diperbolehkan.");
        }

        Map<String, Object> response = new LinkedHashMap<>();
        try (QueryExecution execution = QueryExecutionFactory.create(query, model)) {
            if (query.isAskType()) {
                response.put("type", "ASK");
                response.put("result", execution.execAsk());
                response.put("count", 1);
            } else {
                ResultSet resultSet = execution.execSelect();
                List<String> variables = new ArrayList<>(resultSet.getResultVars());
                List<Map<String, String>> rows = new ArrayList<>();
                final int maxRows = 500;
                while (resultSet.hasNext() && rows.size() < maxRows) {
                    QuerySolution solution = resultSet.nextSolution();
                    Map<String, String> row = new LinkedHashMap<>();
                    for (String variable : variables) {
                        row.put(variable, displayNode(solution.get(variable)));
                    }
                    rows.add(row);
                }
                boolean truncated = resultSet.hasNext();
                response.put("type", "SELECT");
                response.put("variables", variables);
                response.put("results", rows);
                response.put("count", rows.size());
                response.put("truncated", truncated);
            }
        }
        response.put("executionTime", (System.nanoTime() - started) / 1_000_000.0);
        response.put("success", true);
        return response;
    }

    private Resource validateLocalResource(String uri) {
        if (uri == null || uri.isBlank()) {
            return null;
        }
        String trimmed = uri.trim();
        try {
            URI parsed = URI.create(trimmed);
            if (parsed.getScheme() == null) {
                return null;
            }
        } catch (IllegalArgumentException ex) {
            return null;
        }
        Resource res = model.getResource(trimmed);
        boolean hasStatements = model.listStatements(res, null, (RDFNode) null).hasNext()
                || model.listStatements(null, null, res).hasNext();
        return hasStatements ? res : null;
    }

    public Map<String, Object> getEntityDetail(String uri) {
        Resource res = validateLocalResource(uri);
        if (res == null) {
            return null;
        }
        String cleanUri = res.getURI();
        String localName = OntologyIndex.extractLocalName(cleanUri);
        OntologyIndex.EntityEntry indexed = ontologyIndex != null ? ontologyIndex.getByUri(cleanUri) : null;

        List<Map<String, String>> types = new ArrayList<>();
        String primaryType = indexed != null ? indexed.primaryType : "Entity";
        String primaryTypeLabel = indexed != null ? indexed.primaryTypeLabel : "Entitas";

        StmtIterator typeIt = res.listProperties(RDF.type);
        while (typeIt.hasNext()) {
            RDFNode obj = typeIt.nextStatement().getObject();
            if (obj.isURIResource()) {
                String tUri = obj.asResource().getURI();
                String tLocal = OntologyIndex.extractLocalName(tUri);
                if (!"NamedIndividual".equals(tLocal)) {
                    Map<String, String> tMap = new LinkedHashMap<>();
                    tMap.put("uri", tUri);
                    tMap.put("localName", tLocal);
                    tMap.put("label", ontologyIndex != null ? ontologyIndex.getClassLabel(tLocal) : NameNormalizer.humanizeLocalName(tLocal));
                    types.add(tMap);
                }
            }
        }

        String name = indexed != null ? indexed.name : resolveDisplayName(res, localName);
        String label = indexed != null ? indexed.label : getLiteralValue(res, RDFS.label);
        String subtitle = indexed != null ? indexed.subtitle : primaryTypeLabel;

        List<Map<String, Object>> properties = new ArrayList<>();
        Map<String, List<Map<String, Object>>> outgoingGroups = new LinkedHashMap<>();
        Map<String, Map<String, Object>> relatedDedupe = new LinkedHashMap<>();
        Map<String, String> overview = new LinkedHashMap<>();

        StmtIterator stmts = res.listProperties();
        while (stmts.hasNext()) {
            Statement stmt = stmts.nextStatement();
            String predUri = stmt.getPredicate().getURI();
            String predLocal = OntologyIndex.extractLocalName(predUri);
            String predLabel = ontologyIndex != null
                    ? ontologyIndex.getPropertyLabel(predLocal)
                    : NameNormalizer.humanizeLocalName(predLocal);

            RDFNode obj = stmt.getObject();
            Map<String, Object> propRow = new LinkedHashMap<>();
            propRow.put("predicateUri", predUri);
            propRow.put("predicateLocalName", predLocal);
            propRow.put("predicateLabel", predLabel);

            if (obj.isLiteral()) {
                Literal lit = obj.asLiteral();
                String rawVal = lit.getString();
                String dtLocal = lit.getDatatypeURI() != null
                        ? OntologyIndex.extractLocalName(lit.getDatatypeURI())
                        : "";
                String val = IndonesianDateTimeFormatter.formatLiteral(rawVal, dtLocal, predLocal);
                propRow.put("isResource", false);
                propRow.put("value", val);
                if (!dtLocal.isEmpty()) {
                    propRow.put("datatype", dtLocal);
                }
                if (lit.getLanguage() != null && !lit.getLanguage().isBlank()) {
                    propRow.put("language", lit.getLanguage());
                }
                if (!"type".equals(predLocal) && !"label".equals(predLocal)) {
                    overview.merge(predLabel, val, (a, b) -> a.equals(b) ? a : a + ", " + b);
                }
            } else if (obj.isURIResource()) {
                Resource target = obj.asResource();
                String targetUri = target.getURI();
                OntologyIndex.EntityEntry targetEntry = ontologyIndex != null ? ontologyIndex.getByUri(targetUri) : null;
                String targetName = targetEntry != null ? targetEntry.name : resolveDisplayName(target, OntologyIndex.extractLocalName(targetUri));
                String targetType = targetEntry != null ? targetEntry.primaryType : "Resource";
                String targetTypeLabel = targetEntry != null ? targetEntry.primaryTypeLabel : "Resource";
                boolean navigable = targetUri.startsWith(OntologyIndex.NS) && !"type".equals(predLocal);

                propRow.put("isResource", true);
                propRow.put("value", targetName);
                propRow.put("targetUri", targetUri);
                propRow.put("targetType", targetType);
                propRow.put("navigable", navigable);

                if (navigable) {
                    Map<String, Object> relItem = buildRelItem(targetUri, targetName, targetType, targetTypeLabel,
                            targetEntry != null ? targetEntry.subtitle : targetTypeLabel);
                    outgoingGroups.computeIfAbsent(predUri, k -> new ArrayList<>()).add(relItem);
                    relatedDedupe.putIfAbsent(targetUri, buildRelatedEntityItem(targetUri, targetName, targetType, targetTypeLabel,
                            targetEntry != null ? targetEntry.subtitle : targetTypeLabel, predLabel, "outgoing", "Entitas Terhubung"));
                }
            } else {
                propRow.put("isResource", false);
                propRow.put("isBlankNode", true);
                propRow.put("value", obj.toString());
            }
            properties.add(propRow);
        }

        // Incoming relationships
        Map<String, List<Map<String, Object>>> incomingGroups = new LinkedHashMap<>();
        StmtIterator inStmts = model.listStatements(null, null, res);
        while (inStmts.hasNext()) {
            Statement stmt = inStmts.nextStatement();
            Resource subj = stmt.getSubject();
            if (!subj.isURIResource()) {
                continue;
            }
            String subjUri = subj.getURI();
            if (!subjUri.startsWith(OntologyIndex.NS)) {
                continue;
            }
            String predUri = stmt.getPredicate().getURI();
            String predLocal = OntologyIndex.extractLocalName(predUri);
            String predLabel = ontologyIndex != null
                    ? ontologyIndex.getPropertyLabel(predLocal)
                    : NameNormalizer.humanizeLocalName(predLocal);
            OntologyIndex.EntityEntry subjEntry = ontologyIndex != null ? ontologyIndex.getByUri(subjUri) : null;
            String subjName = subjEntry != null ? subjEntry.name : resolveDisplayName(subj, OntologyIndex.extractLocalName(subjUri));
            String subjType = subjEntry != null ? subjEntry.primaryType : "Entity";
            String subjTypeLabel = subjEntry != null ? subjEntry.primaryTypeLabel : "Entitas";

            Map<String, Object> relItem = buildRelItem(subjUri, subjName, subjType, subjTypeLabel,
                    subjEntry != null ? subjEntry.subtitle : subjTypeLabel);
            incomingGroups.computeIfAbsent(predUri, k -> new ArrayList<>()).add(relItem);
            relatedDedupe.putIfAbsent(subjUri, buildRelatedEntityItem(subjUri, subjName, subjType, subjTypeLabel,
                    subjEntry != null ? subjEntry.subtitle : subjTypeLabel, predLabel + " (dari)", "incoming", "Entitas Terhubung"));
        }

        List<Map<String, Object>> relationships = new ArrayList<>();
        appendRelationshipGroups(relationships, outgoingGroups, "outgoing");
        appendRelationshipGroups(relationships, incomingGroups, "incoming");

        if ("PenyelenggaraanMataKuliah".equals(primaryType)) {
            combineClassScheduleOverview(overview, outgoingGroups);
        } else if ("RuangKelas".equals(primaryType)
                || "Ruangan".equals(primaryType)
                || "RuangSeminar".equals(primaryType)
                || "Laboratorium".equals(primaryType)) {
            formatRoomOverview(overview, outgoingGroups);
        }

        List<Map<String, Object>> overviewSections = buildOverviewSections(cleanUri, primaryType, relationships);

        // Build readable Related Entities: 2-hop peer discovery first, then 1-hop connected entities
        Map<String, Map<String, Object>> peerAndRelated = new LinkedHashMap<>();
        discoverPeerEntities(cleanUri, primaryType, peerAndRelated);
        for (Map.Entry<String, Map<String, Object>> entry : relatedDedupe.entrySet()) {
            peerAndRelated.putIfAbsent(entry.getKey(), entry.getValue());
        }

        Map<String, Object> entity = new LinkedHashMap<>();
        entity.put("uri", cleanUri);
        entity.put("localName", localName);
        entity.put("name", name);
        entity.put("label", label);
        entity.put("primaryType", primaryType);
        entity.put("primaryTypeLabel", primaryTypeLabel);
        entity.put("types", types);
        entity.put("subtitle", subtitle);
        if ("Dosen".equals(primaryType)) {
            String norm = indexed != null ? indexed.normalizedName : NameNormalizer.normalizeName(name);
            String photoUrl = resolveLecturerPhotoUrl(localName, norm);
            if (photoUrl != null) {
                entity.put("photoUrl", photoUrl);
            }
        }
        entity.put("overview", overview);
        entity.put("overviewSections", overviewSections);
        entity.put("properties", properties);
        entity.put("relationships", relationships);
        entity.put("relatedEntities", new ArrayList<>(peerAndRelated.values()).stream().limit(24).toList());
        return entity;
    }

    public Map<String, Object> getEntityRelationships(String uri) {
        Map<String, Object> detail = getEntityDetail(uri);
        if (detail == null) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("uri", detail.get("uri"));
        result.put("name", detail.get("name"));
        result.put("primaryType", detail.get("primaryType"));
        result.put("relationships", detail.get("relationships"));
        result.put("relatedEntities", detail.get("relatedEntities"));
        return result;
    }

    private void appendRelationshipGroups(
            List<Map<String, Object>> target,
            Map<String, List<Map<String, Object>>> groups,
            String direction) {
        for (Map.Entry<String, List<Map<String, Object>>> entry : groups.entrySet()) {
            String predUri = entry.getKey();
            String predLocal = OntologyIndex.extractLocalName(predUri);
            String predLabel = ontologyIndex != null
                    ? ontologyIndex.getPropertyLabel(predLocal)
                    : NameNormalizer.humanizeLocalName(predLocal);

            // Deduplicate items by URI within each group
            Map<String, Map<String, Object>> uniqueItems = new LinkedHashMap<>();
            for (Map<String, Object> item : entry.getValue()) {
                uniqueItems.putIfAbsent((String) item.get("uri"), item);
            }

            Map<String, Object> group = new LinkedHashMap<>();
            group.put("predicateUri", predUri);
            group.put("predicateLocalName", predLocal);
            group.put("predicateLabel", predLabel);
            group.put("direction", direction);
            group.put("count", uniqueItems.size());
            group.put("items", new ArrayList<>(uniqueItems.values()));
            target.add(group);
        }
    }

    private List<Map<String, Object>> buildOverviewSections(
            String uri, String primaryType, List<Map<String, Object>> relationships) {
        List<Map<String, Object>> sections = new ArrayList<>();

        if ("Dosen".equals(primaryType)) {
            // 1. Bidang Keahlian
            addRelGroupAsSection(sections, relationships, "memilikiBidangKeahlian", "Bidang Keahlian");

            // 2. Mata Kuliah yang Diampu (derived from mengampuMataKuliah or mengampu -> diselenggarakanUntuk)
            String mkSparql = """
                PREFIX : <http://example.org/ontologi-informatika#>
                SELECT DISTINCT ?mk WHERE {
                    VALUES ?d { <%s> }
                    { ?d :mengampuMataKuliah ?mk . }
                    UNION
                    { ?d :mengampu ?kelas . ?kelas :diselenggarakanUntuk ?mk . }
                    UNION
                    { ?kelas :diampuOleh ?d ; :diselenggarakanUntuk ?mk . }
                }
                """.formatted(uri);
            List<Map<String, Object>> mkItems = collectEntitiesFromSparql(mkSparql, "mk");
            if (!mkItems.isEmpty()) {
                sections.add(makeOverviewSection("Mata Kuliah yang Diampu", mkItems));
            }

            // 3. Kelas yang Diampu
            addRelGroupAsSection(sections, relationships, "mengampu", "Kelas yang Diampu");

            // 4. Other key outgoing lecturer relations
            addRelGroupAsSection(sections, relationships, "membimbingAkademik", "Mahasiswa Bimbingan Akademik");
            addRelGroupAsSection(sections, relationships, "membimbingTugasAkhir", "Membimbing Tugas Akhir");
            addRelGroupAsSection(sections, relationships, "mengujiTugasAkhir", "Menguji Tugas Akhir");
            addRelGroupAsSection(sections, relationships, "jabatanFungsional", "Jabatan Fungsional");
            addRelGroupAsSection(sections, relationships, "bekerjaDiProgramStudi", "Program Studi");
            addRelGroupAsSection(sections, relationships, "memilikiSertifikasi", "Sertifikasi");
            return sections;
        }

        // For all other entity types, expose outgoing resource relationship groups as clickable overview sections
        for (Map<String, Object> group : relationships) {
            if (!"outgoing".equals(group.get("direction"))) {
                continue;
            }
            if ("PenyelenggaraanMataKuliah".equals(primaryType)
                    && "padaHari".equals(group.get("predicateLocalName"))) {
                continue;
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) group.get("items");
            if (items != null && !items.isEmpty()) {
                sections.add(makeOverviewSection((String) group.get("predicateLabel"), items));
            }
        }
        return sections;
    }

    private void formatRoomOverview(
            Map<String, String> overview,
            Map<String, List<Map<String, Object>>> outgoingGroups) {
        Map<String, String> ordered = new LinkedHashMap<>();
        String nama = removeKeyIgnoreCase(overview, "nama");
        if (!nama.isBlank()) ordered.put("Nama ruangan", nama);

        List<Map<String, Object>> gedungItems = outgoingGroups.get(OntologyIndex.NS + "beradaDiGedung");
        if (gedungItems != null && !gedungItems.isEmpty()) {
            ordered.put("Gedung", String.valueOf(gedungItems.get(0).get("name")));
        }

        String lantai = removeKeyIgnoreCase(overview, "lantai");
        if (!lantai.isBlank()) ordered.put("Lantai", lantai);

        String nomor = removeKeyIgnoreCase(overview, "nomor ruangan");
        if (!nomor.isBlank()) ordered.put("Nomor ruangan", nomor);

        String barisan = removeKeyIgnoreCase(overview, "barisan ruangan");
        if (!barisan.isBlank()) ordered.put("Barisan", barisan);

        String deskripsi = removeKeyIgnoreCase(overview, "deskripsi lokasi");
        if (!deskripsi.isBlank()) ordered.put("Deskripsi lokasi", deskripsi);

        // Preserve any remaining attributes (e.g. kode ruangan, lokasi, kapasitas)
        ordered.putAll(overview);
        overview.clear();
        overview.putAll(ordered);
    }

    private String removeKeyIgnoreCase(Map<String, String> map, String targetKey) {
        String matched = null;
        for (String k : map.keySet()) {
            if (k.equalsIgnoreCase(targetKey)) {
                matched = k;
                break;
            }
        }
        return matched == null ? "" : map.remove(matched);
    }

    private void combineClassScheduleOverview(
            Map<String, String> overview,
            Map<String, List<Map<String, Object>>> outgoingGroups) {
        List<Map<String, Object>> hariItems = outgoingGroups.get(OntologyIndex.NS + "padaHari");
        String hari = (hariItems != null && !hariItems.isEmpty())
                ? String.valueOf(hariItems.get(0).get("name"))
                : "";
        String jamMulai = removeAndStripPukul(overview, "jam mulai");
        String jamSelesai = removeAndStripPukul(overview, "jam selesai");

        if (!hari.isBlank() && !jamMulai.isBlank()) {
            String timeRange = !jamSelesai.isBlank() ? jamMulai + "–" + jamSelesai : jamMulai;
            overview.put("Dilaksanakan pada", hari + ", pukul " + timeRange);
        } else if (!hari.isBlank()) {
            overview.put("Dilaksanakan pada", hari);
        } else if (!jamMulai.isBlank()) {
            String timeRange = !jamSelesai.isBlank() ? jamMulai + "–" + jamSelesai : jamMulai;
            overview.put("Dilaksanakan pada", "pukul " + timeRange);
        }
    }

    private String removeAndStripPukul(Map<String, String> overview, String targetKey) {
        String matchedKey = null;
        for (String key : overview.keySet()) {
            if (key.equalsIgnoreCase(targetKey)) {
                matchedKey = key;
                break;
            }
        }
        if (matchedKey == null) {
            return "";
        }
        String raw = overview.remove(matchedKey);
        return raw == null ? "" : raw.trim().replaceFirst("(?i)^pukul\\s+", "");
    }

    private void addRelGroupAsSection(
            List<Map<String, Object>> sections,
            List<Map<String, Object>> relationships,
            String predicateLocal,
            String title) {
        for (Map<String, Object> group : relationships) {
            if ("outgoing".equals(group.get("direction")) && predicateLocal.equals(group.get("predicateLocalName"))) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> items = (List<Map<String, Object>>) group.get("items");
                if (items != null && !items.isEmpty()) {
                    sections.add(makeOverviewSection(title, items));
                }
                return;
            }
        }
    }

    private Map<String, Object> makeOverviewSection(String title, List<Map<String, Object>> items) {
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("title", title);
        section.put("count", items.size());
        section.put("items", items);
        return section;
    }

    private List<Map<String, Object>> collectEntitiesFromSparql(String sparql, String varName) {
        Map<String, Map<String, Object>> dedupe = new LinkedHashMap<>();
        Query query = QueryFactory.create(sparql);
        try (QueryExecution execution = QueryExecutionFactory.create(query, model)) {
            ResultSet rs = execution.execSelect();
            while (rs.hasNext()) {
                QuerySolution sol = rs.nextSolution();
                if (!sol.contains(varName) || !sol.get(varName).isURIResource()) continue;
                String targetUri = sol.getResource(varName).getURI();
                OntologyIndex.EntityEntry entry = ontologyIndex != null ? ontologyIndex.getByUri(targetUri) : null;
                if (entry != null) {
                    dedupe.putIfAbsent(targetUri, buildRelItem(targetUri, entry.name, entry.primaryType, entry.primaryTypeLabel, entry.subtitle));
                }
            }
        }
        return dedupe.values().stream()
                .sorted((a, b) -> String.valueOf(a.get("name")).compareToIgnoreCase(String.valueOf(b.get("name"))))
                .toList();
    }

    private void discoverPeerEntities(
            String uri,
            String primaryType,
            Map<String, Map<String, Object>> target) {
        if ("Dosen".equals(primaryType)) {
            // 1. Prioritize peer lecturers teaching the same MataKuliah
            String coursePeers = """
                PREFIX : <http://example.org/ontologi-informatika#>
                SELECT DISTINCT ?other ?mkName WHERE {
                    { <%s> :mengampu ?c1 . } UNION { ?c1 :diampuOleh <%s> . }
                    ?c1 :diselenggarakanUntuk ?mk .
                    ?c2 :diselenggarakanUntuk ?mk .
                    { ?other :mengampu ?c2 . } UNION { ?c2 :diampuOleh ?other . }
                    ?other a :Dosen .
                    FILTER(?other != <%s>)
                    OPTIONAL { ?mk :nama ?mkName }
                }
                LIMIT 15
                """.formatted(uri, uri, uri);
            addPeersFromSparql(coursePeers, "other", "mkName", "Sama-sama mengampu ", "Dosen Terkait", target);

            // 2. Peer lecturers sharing the same BidangKeahlian
            String areaPeers = """
                PREFIX : <http://example.org/ontologi-informatika#>
                SELECT DISTINCT ?other ?areaName WHERE {
                    <%s> :memilikiBidangKeahlian ?area .
                    ?other a :Dosen ; :memilikiBidangKeahlian ?area .
                    FILTER(?other != <%s>)
                    OPTIONAL { ?area :nama ?areaName }
                }
                LIMIT 12
                """.formatted(uri, uri);
            addPeersFromSparql(areaPeers, "other", "areaName", "Sama-sama ahli ", "Dosen Terkait", target);
        } else if ("MataKuliah".equals(primaryType)) {
            // 1. Prioritize peer courses taught by the same lecturer
            String lecturerPeers = """
                PREFIX : <http://example.org/ontologi-informatika#>
                SELECT DISTINCT ?other ?dosenName WHERE {
                    ?c1 :diselenggarakanUntuk <%s> ; :diampuOleh ?d .
                    ?c2 :diampuOleh ?d ; :diselenggarakanUntuk ?other .
                    ?other a :MataKuliah .
                    FILTER(?other != <%s>)
                    OPTIONAL { ?d :nama ?dosenName }
                }
                LIMIT 10
                """.formatted(uri, uri);
            addPeersFromSparql(lecturerPeers, "other", "dosenName", "Diampu dosen sama: ", "Mata Kuliah Terkait", target);

            // 2. Peer courses sharing the same Kompetensi
            String compPeers = """
                PREFIX : <http://example.org/ontologi-informatika#>
                SELECT DISTINCT ?other ?compName WHERE {
                    <%s> :mendukungKompetensi ?comp .
                    ?other a :MataKuliah ; :mendukungKompetensi ?comp .
                    FILTER(?other != <%s>)
                    OPTIONAL { ?comp :nama ?compName }
                }
                LIMIT 8
                """.formatted(uri, uri);
            addPeersFromSparql(compPeers, "other", "compName", "Kompetensi sama: ", "Mata Kuliah Terkait", target);
        } else if ("PenyelenggaraanMataKuliah".equals(primaryType)) {
            // 1. Other classes for the same MataKuliah
            String sameCourse = """
                PREFIX : <http://example.org/ontologi-informatika#>
                SELECT DISTINCT ?other ?mkName WHERE {
                    <%s> :diselenggarakanUntuk ?mk .
                    ?other a :PenyelenggaraanMataKuliah ; :diselenggarakanUntuk ?mk .
                    FILTER(?other != <%s>)
                    OPTIONAL { ?mk :nama ?mkName }
                }
                LIMIT 10
                """.formatted(uri, uri);
            addPeersFromSparql(sameCourse, "other", "mkName", "Mata kuliah sama: ", "Kelas Terkait", target);

            // 2. Other classes taught by the same lecturer
            String sameDosen = """
                PREFIX : <http://example.org/ontologi-informatika#>
                SELECT DISTINCT ?other ?dosenName WHERE {
                    <%s> :diampuOleh ?d .
                    ?other a :PenyelenggaraanMataKuliah ; :diampuOleh ?d .
                    FILTER(?other != <%s>)
                    OPTIONAL { ?d :nama ?dosenName }
                }
                LIMIT 10
                """.formatted(uri, uri);
            addPeersFromSparql(sameDosen, "other", "dosenName", "Dosen pengampu sama: ", "Kelas Terkait", target);
        } else if ("Mahasiswa".equals(primaryType)) {
            // 1. Peer students in the same angkatan
            String sameAngkatan = """
                PREFIX : <http://example.org/ontologi-informatika#>
                SELECT DISTINCT ?other ?ang WHERE {
                    <%s> :angkatan ?ang .
                    ?other a :Mahasiswa ; :angkatan ?ang .
                    FILTER(?other != <%s>)
                }
                LIMIT 10
                """.formatted(uri, uri);
            addPeersFromSparql(sameAngkatan, "other", "ang", "Angkatan sama: ", "Mahasiswa Terkait", target);
        } else if ("RuangKelas".equals(primaryType) || "Ruangan".equals(primaryType)
                || "RuangSeminar".equals(primaryType) || "Laboratorium".equals(primaryType)) {
            // Peer rooms in the same Gedung & Lantai
            String sameFloor = """
                PREFIX : <http://example.org/ontologi-informatika#>
                SELECT DISTINCT ?other ?gedungName WHERE {
                    <%s> :beradaDiGedung ?g ; :lantai ?l .
                    ?other :beradaDiGedung ?g ; :lantai ?l .
                    FILTER(?other != <%s>)
                    OPTIONAL { ?g :nama ?gedungName }
                }
                LIMIT 10
                """.formatted(uri, uri);
            addPeersFromSparql(sameFloor, "other", "gedungName", "Lantai sama di Gedung ", "Ruangan Terkait", target);
        }
    }

    private void addPeersFromSparql(
            String sparql,
            String entityVar,
            String reasonVar,
            String reasonPrefix,
            String groupName,
            Map<String, Map<String, Object>> target) {
        Query query = QueryFactory.create(sparql);
        try (QueryExecution execution = QueryExecutionFactory.create(query, model)) {
            ResultSet rs = execution.execSelect();
            while (rs.hasNext()) {
                QuerySolution sol = rs.nextSolution();
                if (!sol.contains(entityVar) || !sol.get(entityVar).isURIResource()) continue;
                String peerUri = sol.getResource(entityVar).getURI();
                OntologyIndex.EntityEntry entry = ontologyIndex != null ? ontologyIndex.getByUri(peerUri) : null;
                if (entry == null) continue;
                String reasonDetail = sol.contains(reasonVar) && sol.get(reasonVar).isLiteral()
                        ? sol.getLiteral(reasonVar).getString()
                        : "";
                String reason = reasonDetail.isBlank() ? groupName : reasonPrefix + reasonDetail;
                target.putIfAbsent(peerUri, buildRelatedEntityItem(
                        peerUri, entry.name, entry.primaryType, entry.primaryTypeLabel,
                        entry.subtitle, reason, "peer", groupName));
            }
        }
    }

    private Map<String, Object> buildRelItem(String uri, String name, String type, String typeLabel, String subtitle) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("uri", uri);
        item.put("name", name);
        item.put("type", type);
        item.put("typeLabel", typeLabel);
        item.put("subtitle", subtitle);
        if ("Dosen".equals(type)) {
            String local = OntologyIndex.extractLocalName(uri);
            OntologyIndex.EntityEntry entry = ontologyIndex != null ? ontologyIndex.getByUri(uri) : null;
            String norm = entry != null ? entry.normalizedName : NameNormalizer.normalizeName(name);
            String photoUrl = resolveLecturerPhotoUrl(local, norm);
            if (photoUrl != null) {
                item.put("photoUrl", photoUrl);
            }
        }
        return item;
    }

    private Map<String, Object> buildRelatedEntityItem(
            String uri, String name, String type, String typeLabel, String subtitle,
            String relationLabel, String direction, String group) {
        Map<String, Object> item = buildRelItem(uri, name, type, typeLabel, subtitle);
        item.put("relationLabel", relationLabel);
        item.put("direction", direction);
        item.put("group", group);
        return item;
    }

    private String resolveDisplayName(Resource res, String fallbackLocal) {
        String nama = getLiteralValue(res, model.getProperty(OntologyIndex.NS + "nama"));
        if (!nama.isBlank()) return nama;
        String label = getLiteralValue(res, RDFS.label);
        if (!label.isBlank()) return label;
        return NameNormalizer.humanizeLocalName(fallbackLocal);
    }

    private String getLiteralValue(Resource res, org.apache.jena.rdf.model.Property prop) {
        StmtIterator it = res.listProperties(prop);
        while (it.hasNext()) {
            RDFNode obj = it.nextStatement().getObject();
            if (obj.isLiteral()) {
                String val = obj.asLiteral().getString();
                if (val != null && !val.isBlank()) return val.trim();
            }
        }
        return "";
    }

    public String displayNode(RDFNode node) {
        if (node == null) return "";
        if (node.isLiteral()) {
            String value = node.asLiteral().getString();
            String language = node.asLiteral().getLanguage();
            return language == null || language.isBlank() ? value : value + " [" + language + "]";
        }
        if (node.isURIResource()) {
            String uri = node.asResource().getURI();
            int split = Math.max(uri.lastIndexOf('#'), uri.lastIndexOf('/'));
            String localName = split >= 0 && split < uri.length() - 1
                    ? uri.substring(split + 1) : uri;
            return localName + "  (" + uri + ")";
        }
        return node.toString();
    }

    private String escapeSparqlString(String value) {
        return value.replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", " ")
                    .replace("\r", " ");
    }
}
