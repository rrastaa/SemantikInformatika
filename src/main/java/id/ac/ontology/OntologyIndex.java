package id.ac.ontology;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.ResIterator;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.rdf.model.StmtIterator;
import org.apache.jena.vocabulary.OWL;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/**
 * In-memory introspection index built once from the loaded Apache Jena Model.
 * Enables fast, flexible, ranked global entity search without mutating or
 * reloading the underlying RDF/OWL model.
 */
public class OntologyIndex {

    public static final String NS = "http://example.org/ontologi-informatika#";

    private static final Set<String> META_TYPES = Set.of(
            OWL.NamedIndividual.getURI(),
            OWL.Class.getURI(),
            OWL.ObjectProperty.getURI(),
            OWL.DatatypeProperty.getURI(),
            OWL.FunctionalProperty.getURI(),
            OWL.TransitiveProperty.getURI(),
            OWL.AsymmetricProperty.getURI(),
            OWL.IrreflexiveProperty.getURI(),
            OWL.Restriction.getURI(),
            OWL.Ontology.getURI(),
            OWL.AllDifferent.getURI(),
            OWL.AllDisjointClasses.getURI(),
            RDFS.Datatype.getURI()
    );

    private static final Set<String> CODE_PREDICATES = Set.of(
            "nidn", "nim", "kodeMataKuliah", "kodeMataKuliahLama",
            "kodeKelas", "kodeRuangan", "kodeProgramStudi",
            "nomorSertifikat", "nomorSKAkreditasi"
    );

    private final List<EntityEntry> entries = new ArrayList<>();
    private final Map<String, EntityEntry> byUri = new HashMap<>();
    private final Map<String, String> classLabels = new LinkedHashMap<>();
    private final Map<String, String> propertyLabels = new LinkedHashMap<>();
    private final List<Map<String, Object>> entityTypes = new ArrayList<>();

    private long classCount;
    private long individualCount;
    private long objectPropertyCount;
    private long datatypePropertyCount;

    public static class EntityEntry {
        public final String uri;
        public final String localName;
        public final String name;
        public final String label;
        public final String normalizedName;
        public final String compactLocalName;
        public final List<String> nameTokens;
        public final String primaryType;
        public final String primaryTypeLabel;
        public final List<String> allTypes;
        public final String subtitle;
        public final Map<String, String> cardProperties;
        public final List<String> codes;
        public final List<String> attributeTexts;
        public final List<String> relationTexts;
        public final String searchableCorpus;
        public final int relationCount;

        public EntityEntry(
                String uri,
                String localName,
                String name,
                String label,
                String normalizedName,
                String compactLocalName,
                List<String> nameTokens,
                String primaryType,
                String primaryTypeLabel,
                List<String> allTypes,
                String subtitle,
                Map<String, String> cardProperties,
                List<String> codes,
                List<String> attributeTexts,
                List<String> relationTexts,
                String searchableCorpus,
                int relationCount) {
            this.uri = uri;
            this.localName = localName;
            this.name = name;
            this.label = label;
            this.normalizedName = normalizedName;
            this.compactLocalName = compactLocalName;
            this.nameTokens = nameTokens;
            this.primaryType = primaryType;
            this.primaryTypeLabel = primaryTypeLabel;
            this.allTypes = allTypes;
            this.subtitle = subtitle;
            this.cardProperties = cardProperties;
            this.codes = codes;
            this.attributeTexts = attributeTexts;
            this.relationTexts = relationTexts;
            this.searchableCorpus = searchableCorpus;
            this.relationCount = relationCount;
        }
    }

    public static class SearchHit {
        public final EntityEntry entry;
        public final int score;
        public final String matchReason;

        public SearchHit(EntityEntry entry, int score, String matchReason) {
            this.entry = entry;
            this.score = score;
            this.matchReason = matchReason;
        }
    }

    public OntologyIndex(Model model) {
        build(model);
    }

    private void build(Model model) {
        this.classCount = countResourcesOfType(model, OWL.Class);
        this.objectPropertyCount = countResourcesOfType(model, OWL.ObjectProperty);
        this.datatypePropertyCount = countResourcesOfType(model, OWL.DatatypeProperty);

        // Collect class and property labels first
        collectLabels(model, OWL.Class, classLabels);
        collectLabels(model, OWL.ObjectProperty, propertyLabels);
        collectLabels(model, OWL.DatatypeProperty, propertyLabels);

        // Identify all individual/entity URI resources (any subject with rdf:type that is not purely schema/meta)
        Set<String> candidateUris = new LinkedHashSet<>();
        ResIterator subjects = model.listSubjects();
        while (subjects.hasNext()) {
            Resource res = subjects.nextResource();
            if (!res.isURIResource()) {
                continue;
            }
            String uri = res.getURI();
            if (isSchemaOrMetaOnly(res)) {
                continue;
            }
            candidateUris.add(uri);
        }

        this.individualCount = candidateUris.size();

        Property namaProp = model.getProperty(NS + "nama");
        Property judulTaProp = model.getProperty(NS + "judulTugasAkhir");
        Property namaSertProp = model.getProperty(NS + "namaSertifikasi");

        Map<String, Integer> typeCounts = new LinkedHashMap<>();

        for (String uri : candidateUris) {
            Resource res = model.getResource(uri);
            String localName = extractLocalName(uri);

            List<String> allTypes = new ArrayList<>();
            StmtIterator typeIt = res.listProperties(RDF.type);
            while (typeIt.hasNext()) {
                RDFNode obj = typeIt.nextStatement().getObject();
                if (obj.isURIResource()) {
                    String typeUri = obj.asResource().getURI();
                    if (!META_TYPES.contains(typeUri)) {
                        allTypes.add(extractLocalName(typeUri));
                    }
                }
            }

            String primaryType = allTypes.isEmpty() ? "Entity" : allTypes.get(0);
            String primaryTypeLabel = classLabels.getOrDefault(primaryType, NameNormalizer.humanizeLocalName(primaryType));
            typeCounts.merge(primaryType, 1, Integer::sum);

            String label = getFirstLiteral(res, RDFS.label);
            String nama = getFirstLiteral(res, namaProp);
            if (nama.isBlank()) {
                nama = getFirstLiteral(res, judulTaProp);
            }
            if (nama.isBlank()) {
                nama = getFirstLiteral(res, namaSertProp);
            }
            String rawDisplayName = !nama.isBlank() ? nama : (!label.isBlank() ? label : NameNormalizer.humanizeLocalName(localName));
            String displayName = "PenyelenggaraanMataKuliah".equals(primaryType)
                    ? NameNormalizer.formatClassDisplayName(rawDisplayName)
                    : rawDisplayName;

            String normalizedName = NameNormalizer.normalizeName(displayName);
            List<String> nameTokens = NameNormalizer.tokenize(normalizedName);
            String compactLocal = NameNormalizer.compactAlnum(localName);

            List<String> codes = new ArrayList<>();
            List<String> attributeTexts = new ArrayList<>();
            if (!rawDisplayName.equals(displayName)) {
                attributeTexts.add(rawDisplayName.toLowerCase(Locale.ROOT));
            }
            List<String> relationTexts = new ArrayList<>();
            Map<String, String> literalMap = new LinkedHashMap<>();
            Map<String, List<String>> relLabelMap = new LinkedHashMap<>();
            int relCount = 0;

            StmtIterator stmts = res.listProperties();
            while (stmts.hasNext()) {
                Statement stmt = stmts.nextStatement();
                String predLocal = extractLocalName(stmt.getPredicate().getURI());
                if ("type".equals(predLocal)) {
                    continue;
                }
                RDFNode obj = stmt.getObject();
                if (obj.isLiteral()) {
                    String val = obj.asLiteral().getString();
                    if (val != null && !val.isBlank()) {
                        String dtLocal = obj.asLiteral().getDatatypeURI() != null
                                ? extractLocalName(obj.asLiteral().getDatatypeURI())
                                : "";
                        String formatted = IndonesianDateTimeFormatter.formatLiteral(val, dtLocal, predLocal);
                        attributeTexts.add(val.toLowerCase(Locale.ROOT));
                        attributeTexts.add((NameNormalizer.humanizeLocalName(predLocal) + " " + val).toLowerCase(Locale.ROOT));
                        if (!formatted.equals(val)) {
                            attributeTexts.add(formatted.toLowerCase(Locale.ROOT));
                        }
                        literalMap.putIfAbsent(predLocal, formatted);
                        if (CODE_PREDICATES.contains(predLocal)) {
                            codes.add(val.trim());
                        }
                    }
                } else if (obj.isURIResource()) {
                    relCount++;
                    Resource target = obj.asResource();
                    String targetName = resolveQuickName(model, target, namaProp);
                    if (!targetName.isBlank()) {
                        relationTexts.add(targetName.toLowerCase(Locale.ROOT));
                        relLabelMap.computeIfAbsent(predLocal, k -> new ArrayList<>()).add(targetName);
                    }
                    // Include target aliases/abbreviations (e.g. singkatanGedung, aliasGedung, namaLengkapGedung)
                    StmtIterator targetStmts = target.listProperties();
                    while (targetStmts.hasNext()) {
                        Statement ts = targetStmts.nextStatement();
                        String tPred = extractLocalName(ts.getPredicate().getURI());
                        if (ts.getObject().isLiteral() && (tPred.contains("Gedung") || "label".equals(tPred))) {
                            String tVal = ts.getObject().asLiteral().getString();
                            if (tVal != null && !tVal.isBlank()) {
                                relationTexts.add(tVal.toLowerCase(Locale.ROOT));
                            }
                        }
                    }
                }
            }

            // Also count incoming relations for richer context
            StmtIterator incomingIt = model.listStatements(null, null, res);
            while (incomingIt.hasNext()) {
                Statement inStmt = incomingIt.nextStatement();
                relCount++;
                Resource subj = inStmt.getSubject();
                if (subj.isURIResource()) {
                    String subjName = resolveQuickName(model, subj, namaProp);
                    if (!subjName.isBlank()) {
                        relationTexts.add(subjName.toLowerCase(Locale.ROOT));
                    }
                }
            }

            Map<String, String> cardProps = buildCardProperties(primaryType, literalMap, relLabelMap, relCount);
            String subtitle = buildSubtitle(primaryType, primaryTypeLabel, literalMap, relLabelMap);
            String searchableCorpus = (displayName + " " + label + " " + localName + " " + primaryType + " " + primaryTypeLabel
                    + " " + String.join(" ", codes)
                    + " " + String.join(" ", attributeTexts)
                    + " " + String.join(" ", relationTexts))
                    .toLowerCase(Locale.ROOT)
                    .replaceAll("[._-]", " ")
                    .replaceAll("\\s+", " ");

            EntityEntry entry = new EntityEntry(
                    uri,
                    localName,
                    displayName,
                    label,
                    normalizedName,
                    compactLocal,
                    nameTokens,
                    primaryType,
                    primaryTypeLabel,
                    allTypes,
                    subtitle,
                    cardProps,
                    codes,
                    attributeTexts,
                    relationTexts,
                    searchableCorpus,
                    relCount
            );
            entries.add(entry);
            byUri.put(uri, entry);
        }

        // Build sorted dynamic type list for frontend filters
        typeCounts.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .forEach(e -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("type", e.getKey());
                    item.put("label", classLabels.getOrDefault(e.getKey(), NameNormalizer.humanizeLocalName(e.getKey())));
                    item.put("count", e.getValue());
                    entityTypes.add(item);
                });
    }

    private boolean isSchemaOrMetaOnly(Resource res) {
        String uri = res.getURI();
        if (!uri.startsWith(NS)) {
            return true;
        }
        boolean hasDomainType = false;
        boolean hasMetaType = false;
        StmtIterator it = res.listProperties(RDF.type);
        while (it.hasNext()) {
            RDFNode obj = it.nextStatement().getObject();
            if (obj.isURIResource()) {
                String t = obj.asResource().getURI();
                if (META_TYPES.contains(t)) {
                    hasMetaType = true;
                } else {
                    hasDomainType = true;
                }
            }
        }
        if (hasDomainType) {
            return false;
        }
        return hasMetaType || !res.listProperties().hasNext();
    }

    private long countResourcesOfType(Model model, Resource type) {
        long count = 0;
        ResIterator it = model.listResourcesWithProperty(RDF.type, type);
        while (it.hasNext()) {
            Resource r = it.nextResource();
            if (r.isURIResource() && r.getURI().startsWith(NS)) {
                count++;
            }
        }
        return count;
    }

    private void collectLabels(Model model, Resource type, Map<String, String> target) {
        ResIterator it = model.listResourcesWithProperty(RDF.type, type);
        while (it.hasNext()) {
            Resource r = it.nextResource();
            if (!r.isURIResource()) {
                continue;
            }
            String local = extractLocalName(r.getURI());
            String lbl = getFirstLiteral(r, RDFS.label);
            if (!lbl.isBlank()) {
                target.put(local, lbl);
            }
        }
    }

    private String resolveQuickName(Model model, Resource res, Property namaProp) {
        String nama = getFirstLiteral(res, namaProp);
        if (!nama.isBlank()) {
            return nama;
        }
        String lbl = getFirstLiteral(res, RDFS.label);
        if (!lbl.isBlank()) {
            return lbl;
        }
        return NameNormalizer.humanizeLocalName(extractLocalName(res.getURI()));
    }

    private String getFirstLiteral(Resource res, Property prop) {
        StmtIterator it = res.listProperties(prop);
        while (it.hasNext()) {
            RDFNode obj = it.nextStatement().getObject();
            if (obj.isLiteral()) {
                String val = obj.asLiteral().getString();
                if (val != null && !val.isBlank()) {
                    return val.trim();
                }
            }
        }
        return "";
    }

    private Map<String, String> buildCardProperties(
            String primaryType,
            Map<String, String> literals,
            Map<String, List<String>> rels,
            int relCount) {
        Map<String, String> props = new LinkedHashMap<>();
        switch (primaryType) {
            case "Dosen" -> {
                putFirst(props, "Jabatan", rels.get("jabatanFungsional"));
                putJoined(props, "Bidang keahlian", rels.get("memilikiBidangKeahlian"), 2);
                putIfPresent(props, "NIDN", literals.get("nidn"));
            }
            case "Mahasiswa" -> {
                putIfPresent(props, "NIM", literals.get("nim"));
                putIfPresent(props, "Angkatan", literals.get("angkatan"));
                putFirst(props, "Status", rels.get("statusMahasiswa"));
                if (!props.containsKey("Status")) {
                    putIfPresent(props, "Status", literals.get("statusMahasiswa"));
                }
                putFirst(props, "Pembimbing", rels.get("dosenPembimbingAkademik"));
            }
            case "MataKuliah" -> {
                putIfPresent(props, "Kode", literals.get("kodeMataKuliah"));
                putIfPresent(props, "SKS", literals.get("jumlahSKS"));
                putJoined(props, "Kompetensi", rels.get("mendukungKompetensi"), 2);
            }
            case "PenyelenggaraanMataKuliah" -> {
                putIfPresent(props, "Kode kelas", literals.get("kodeKelas"));
                putFirst(props, "Mata kuliah", rels.get("diselenggarakanUntuk"));
                putFirst(props, "Dosen", rels.get("diampuOleh"));
                String hari = firstOf(rels.get("padaHari"));
                String jamMulai = stripPukul(literals.get("jamMulai"));
                String jamSelesai = stripPukul(literals.get("jamSelesai"));
                if (!hari.isBlank() && !jamMulai.isBlank()) {
                    props.put("Jadwal", hari + ", pukul " + jamMulai + (!jamSelesai.isBlank() ? " - " + jamSelesai : ""));
                } else if (!hari.isBlank()) {
                    props.put("Hari", hari);
                }
            }
            case "TugasAkhir" -> {
                putFirst(props, "Mahasiswa", rels.get("ditulisOleh"));
                putFirst(props, "Pembimbing", rels.get("dibimbingOleh"));
                putFirst(props, "Bidang", rels.get("bidangTugasAkhir"));
            }
            case "Laboratorium", "RuangKelas", "RuangSeminar", "Ruangan" -> {
                putFirst(props, "Gedung", rels.get("beradaDiGedung"));
                putIfPresent(props, "Lantai", literals.get("lantai"));
                String no = literals.get("nomorRuangan");
                String barisan = literals.get("barisanRuangan");
                if (no != null && barisan != null) {
                    props.put("Nomor / Barisan", "No. " + no + " · Barisan " + barisan);
                } else {
                    putIfPresent(props, "Nomor ruangan", no);
                    putIfPresent(props, "Barisan", barisan);
                }
                putIfPresent(props, "Kode ruangan", literals.get("kodeRuangan"));
                putIfPresent(props, "Kapasitas", literals.get("kapasitas"));
            }
            default -> {
                for (String codeKey : CODE_PREDICATES) {
                    if (literals.containsKey(codeKey)) {
                        props.put(NameNormalizer.humanizeLocalName(codeKey), literals.get(codeKey));
                        break;
                    }
                }
                if (literals.containsKey("tahunAkademik")) {
                    props.put("Tahun akademik", literals.get("tahunAkademik"));
                }
                if (literals.containsKey("comment") && props.size() < 2) {
                    String comment = literals.get("comment");
                    if (!comment.startsWith("[DATA CONTOH]")) {
                        props.put("Keterangan", comment.length() > 90 ? comment.substring(0, 87) + "..." : comment);
                    }
                }
            }
        }
        if (relCount > 0) {
            props.put("Relasi", relCount + " relasi RDF");
        }
        return props;
    }

    private String buildSubtitle(
            String primaryType,
            String primaryTypeLabel,
            Map<String, String> literals,
            Map<String, List<String>> rels) {
        return switch (primaryType) {
            case "Dosen" -> {
                String jab = firstOf(rels.get("jabatanFungsional"));
                yield jab.isBlank() ? primaryTypeLabel : primaryTypeLabel + " · " + jab;
            }
            case "Mahasiswa" -> {
                String nim = literals.getOrDefault("nim", "");
                String ang = literals.getOrDefault("angkatan", "");
                if (!nim.isBlank() && !ang.isBlank()) {
                    yield primaryTypeLabel + " · NIM " + nim + " · Angkatan " + ang;
                }
                yield !nim.isBlank() ? primaryTypeLabel + " · NIM " + nim : primaryTypeLabel;
            }
            case "MataKuliah" -> {
                String kode = literals.getOrDefault("kodeMataKuliah", "");
                String sks = literals.getOrDefault("jumlahSKS", "");
                if (!kode.isBlank() && !sks.isBlank()) {
                    yield primaryTypeLabel + " · " + kode + " · " + sks + " SKS";
                }
                yield !kode.isBlank() ? primaryTypeLabel + " · " + kode : primaryTypeLabel;
            }
            case "PenyelenggaraanMataKuliah" -> {
                String kode = literals.getOrDefault("kodeKelas", "");
                String sem = firstOf(rels.get("padaSemester"));
                if (!kode.isBlank() && !sem.isBlank()) {
                    yield "Kelas · " + kode + " · " + sem;
                }
                yield !kode.isBlank() ? "Kelas · " + kode : "Kelas / Jadwal";
            }
            case "RuangKelas", "RuangSeminar", "Ruangan" -> {
                String gedung = firstOf(rels.get("beradaDiGedung"));
                String lantai = literals.getOrDefault("lantai", "");
                if (!gedung.isBlank() && !lantai.isBlank()) {
                    yield primaryTypeLabel + " · Gedung " + gedung + " · Lantai " + lantai;
                }
                yield !gedung.isBlank() ? primaryTypeLabel + " · Gedung " + gedung : primaryTypeLabel;
            }
            default -> primaryTypeLabel;
        };
    }

    private static void putIfPresent(Map<String, String> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value);
        }
    }

    private static void putFirst(Map<String, String> target, String key, List<String> values) {
        if (values != null && !values.isEmpty()) {
            target.put(key, values.get(0));
        }
    }

    private static void putJoined(Map<String, String> target, String key, List<String> values, int max) {
        if (values != null && !values.isEmpty()) {
            List<String> slice = values.size() > max ? values.subList(0, max) : values;
            String joined = String.join(", ", slice);
            if (values.size() > max) {
                joined += " (+" + (values.size() - max) + ")";
            }
            target.put(key, joined);
        }
    }

    private static String firstOf(List<String> values) {
        return values != null && !values.isEmpty() ? values.get(0) : "";
    }

    private static String stripPukul(String val) {
        if (val == null) return "";
        return val.trim().replaceFirst("(?i)^pukul\\s+", "");
    }

    /**
     * Global ranked entity search implementing the 7-tier relevance hierarchy.
     */
    public List<SearchHit> searchEntities(String rawQuery, String typeFilter, int limit) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return List.of();
        }
        String trimmed = rawQuery.trim();
        Map<String, SearchHit> bestByUri = new LinkedHashMap<>();
        collectEntityHits(trimmed, typeFilter, 0, bestByUri);

        // Expand domain synonyms (e.g. skripsi -> tugas akhir, lab -> laboratorium, matkul -> mata kuliah)
        for (String variant : QuerySynonymNormalizer.expandEntityQuery(trimmed)) {
            collectEntityHits(variant, typeFilter, 60, bestByUri);
        }

        List<SearchHit> hits = new ArrayList<>(bestByUri.values());
        hits.sort(Comparator
                .comparingInt((SearchHit h) -> h.score).reversed()
                .thenComparing(h -> h.entry.name, String.CASE_INSENSITIVE_ORDER));

        if (hits.size() > limit) {
            return hits.subList(0, limit);
        }
        return hits;
    }

    private void collectEntityHits(String rawQuery, String typeFilter, int scorePenalty, Map<String, SearchHit> bestByUri) {
        String trimmed = rawQuery.trim();
        String lowerRaw = trimmed.toLowerCase(Locale.ROOT);
        String strippedSapaan = NameNormalizer.stripSapaan(trimmed);
        String normalizedQuery = NameNormalizer.normalizeQuery(trimmed);
        String compactQuery = NameNormalizer.compactAlnum(strippedSapaan);
        String compactRaw = NameNormalizer.compactAlnum(trimmed);
        List<String> queryTokens = NameNormalizer.tokenize(normalizedQuery);

        // Handle shorthand like "Dosen 1" -> "dosencontoh1"
        String aliasCompact = compactRaw
                .replaceFirst("^dosen(\\d+)$", "dosencontoh$1")
                .replaceFirst("^mahasiswa(\\d+)$", "mahasiswacontoh$1");

        for (EntityEntry entry : entries) {
            if (typeFilter != null && !typeFilter.isBlank() && !"all".equalsIgnoreCase(typeFilter)) {
                if (!entry.primaryType.equalsIgnoreCase(typeFilter)
                        && entry.allTypes.stream().noneMatch(t -> t.equalsIgnoreCase(typeFilter))) {
                    continue;
                }
            }

            SearchHit hit = scoreEntry(entry, lowerRaw, normalizedQuery, compactQuery, compactRaw, aliasCompact, queryTokens);
            if (hit != null) {
                int adjustedScore = Math.max(100, hit.score - scorePenalty);
                String reason = scorePenalty > 0 ? "Synonym match (" + hit.matchReason + ")" : hit.matchReason;
                SearchHit existing = bestByUri.get(entry.uri);
                if (existing == null || adjustedScore > existing.score) {
                    bestByUri.put(entry.uri, new SearchHit(entry, adjustedScore, reason));
                }
            }
        }
    }

    private SearchHit scoreEntry(
            EntityEntry entry,
            String lowerRaw,
            String normalizedQuery,
            String compactQuery,
            String compactRaw,
            String aliasCompact,
            List<String> queryTokens) {

        String lowerName = entry.name.toLowerCase(Locale.ROOT);
        String lowerLabel = entry.label.toLowerCase(Locale.ROOT);

        // 1. Exact name / code / localName match
        if (lowerName.equals(lowerRaw)
                || (!lowerLabel.isBlank() && lowerLabel.equals(lowerRaw))
                || entry.localName.equalsIgnoreCase(lowerRaw)
                || entry.compactLocalName.equals(aliasCompact)
                || entry.codes.stream().anyMatch(c -> c.equalsIgnoreCase(lowerRaw))) {
            return new SearchHit(entry, 1000, "Exact match");
        }

        // 2. Exact match after normalization (sapaan + academic title normalization) or compact code match
        if (!normalizedQuery.isEmpty() && entry.normalizedName.equals(normalizedQuery)) {
            return new SearchHit(entry, 900, "Normalized exact match");
        }
        if (!compactQuery.isEmpty() && entry.codes.stream().anyMatch(c -> NameNormalizer.compactAlnum(c).equals(compactQuery))) {
            return new SearchHit(entry, 890, "Normalized code match");
        }

        // 3. Prefix match
        if (!normalizedQuery.isEmpty() && entry.normalizedName.startsWith(normalizedQuery)) {
            return new SearchHit(entry, 840, "Prefix match");
        }
        if (!queryTokens.isEmpty() && entry.nameTokens.stream().anyMatch(t -> t.startsWith(queryTokens.get(0)))) {
            if (queryTokens.size() == 1 || allTokensMatchPrefixOrContain(entry.nameTokens, queryTokens)) {
                return new SearchHit(entry, 800, "Token prefix match");
            }
        }

        // 4. Partial name match (all query tokens appear in name/localName, or substring match)
        if (!normalizedQuery.isEmpty() && entry.normalizedName.contains(normalizedQuery)) {
            return new SearchHit(entry, 740, "Partial name match");
        }
        if (!queryTokens.isEmpty() && allTokensMatchPrefixOrContain(entry.nameTokens, queryTokens)) {
            return new SearchHit(entry, 700, "Token match");
        }
        if (!compactQuery.isEmpty() && entry.compactLocalName.contains(compactQuery)) {
            return new SearchHit(entry, 660, "URI identifier match");
        }

        // 5. Match based on attributes (codes or literals)
        for (String code : entry.codes) {
            if (code.toLowerCase(Locale.ROOT).contains(lowerRaw)) {
                return new SearchHit(entry, 540, "Code match");
            }
        }
        for (String attr : entry.attributeTexts) {
            if (attr.contains(lowerRaw) || (!normalizedQuery.isEmpty() && attr.contains(normalizedQuery))) {
                return new SearchHit(entry, 450, "Attribute match");
            }
        }

        // 6. Match based on relationships (connected entity names)
        for (String rel : entry.relationTexts) {
            if (rel.contains(lowerRaw) || (!normalizedQuery.isEmpty() && rel.contains(normalizedQuery))) {
                return new SearchHit(entry, 300, "Relationship match");
            }
        }

        // 6b. Multi-token semantic match across type + attributes + relationships
        if (queryTokens.size() > 1 && allTokensInCorpus(entry.searchableCorpus, queryTokens)) {
            int bonus = 0;
            String normalizedCleaned = normalizedQuery.replaceAll("[._-]", " ").replaceAll("\\s+", " ").trim();
            if (entry.searchableCorpus.contains(normalizedCleaned)) {
                bonus += 80;
            }
            // Bonus for matching adjacent 2-word pairs (e.g. "lantai 2", "nomor 3", "barisan b")
            for (int i = 0; i < queryTokens.size() - 1; i++) {
                String pair = queryTokens.get(i) + " " + queryTokens.get(i + 1);
                if (entry.searchableCorpus.contains(pair)) {
                    bonus += 25;
                }
            }
            return new SearchHit(entry, 480 + bonus, "Semantic attribute & relation match");
        }

        return null;
    }

    private boolean allTokensInCorpus(String corpus, List<String> tokens) {
        if (corpus == null || corpus.isEmpty() || tokens.isEmpty()) {
            return false;
        }
        for (String token : tokens) {
            String clean = token.replaceAll("[^\\p{Alnum}]", "");
            if (clean.isEmpty()) continue;
            if (!corpus.contains(clean)) {
                return false;
            }
        }
        return true;
    }

    private boolean allTokensMatchPrefixOrContain(List<String> nameTokens, List<String> queryTokens) {
        if (queryTokens.isEmpty() || nameTokens.isEmpty()) {
            return false;
        }
        for (String qt : queryTokens) {
            boolean found = false;
            for (String nt : nameTokens) {
                if (nt.contains(qt)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    /**
     * Resolves the best matching entity URI for a given class (or any class if null),
     * supporting honorifics, partial names, titles, and Dosen1/DosenContoh1 patterns.
     */
    public String findBestEntityUri(String className, String term) {
        if (term == null || term.isBlank()) {
            return null;
        }
        List<SearchHit> hits = searchEntities(term, className, 5);
        return hits.isEmpty() ? null : hits.get(0).entry.uri;
    }

    public EntityEntry getByUri(String uri) {
        return byUri.get(uri);
    }

    public String getPropertyLabel(String localName) {
        return propertyLabels.getOrDefault(localName, NameNormalizer.humanizeLocalName(localName));
    }

    public String getClassLabel(String localName) {
        return classLabels.getOrDefault(localName, NameNormalizer.humanizeLocalName(localName));
    }

    public long getClassCount() {
        return classCount;
    }

    public long getIndividualCount() {
        return individualCount;
    }

    public long getObjectPropertyCount() {
        return objectPropertyCount;
    }

    public long getDatatypePropertyCount() {
        return datatypePropertyCount;
    }

    public List<Map<String, Object>> getEntityTypes() {
        return entityTypes;
    }

    public static String extractLocalName(String uri) {
        if (uri == null) {
            return "";
        }
        int split = Math.max(uri.lastIndexOf('#'), uri.lastIndexOf('/'));
        return split >= 0 && split < uri.length() - 1 ? uri.substring(split + 1) : uri;
    }
}
