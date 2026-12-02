# Informatika Knowledge Explorer (Website Ontology Informatika)

Aplikasi eksplorasi pengetahuan akademik Program Studi Informatika berbasis **Java Spring Boot**, **Apache Jena**, **RDF/OWL**, dan **SPARQL**. Seluruh data entitas, atribut, dan relasi diambil langsung dari file ontology lokal (`src/main/resources/ontology/ontologi-prodi-informatika.rdf`) tanpa database tambahan maupun data dummy.

## Teknologi yang Digunakan

- **Backend**: Java (target build Java 17), Spring Boot 3.4.4, Apache Jena 5.3.0 (`jena-arq`)
- **Frontend**: HTML5, CSS3, Vanilla JavaScript + History API (`/entity?uri=...`, `/sparql`)
- **Knowledge Representation**: RDF/OWL (`http://example.org/ontologi-informatika#`)

## Struktur Project

```text
├── pom.xml
├── README.md
└── src/
    └── main/
        ├── java/id/ac/ontology/
        │   ├── OntologyApplication.java
        │   ├── NameNormalizer.java
        │   ├── OntologyIndex.java
        │   ├── OntologyService.java
        │   ├── SearchController.java
        │   └── WebRouteController.java
        └── resources/
            ├── ontology/
            │   └── ontologi-prodi-informatika.rdf
            └── static/
                ├── index.html
                ├── css/
                │   └── app.css
                └── js/
                    └── app.js
```

## Menjalankan Aplikasi

Dari folder root project, jalankan:

```bash
mvn spring-boot:run
```

Lalu buka `http://localhost:8080` di browser.

Untuk membuild & menjalankan test Maven:

```bash
mvn clean test
```

## Fitur Utama

1. **Smart Global Search & Ranking**
   - Pencarian global terhadap seluruh kelas, individu, atribut literal, kode (`NIM`, `NIDN`, `kodeMataKuliah`, `kodeKelas`, `kodeRuangan`), dan relasi RDF.
   - Normalisasi sapaan (`Pak`, `Bapak`, `Bu`, `Ibu`, `Dosen`), case-insensitive, partial name matching, serta normalisasi gelar akademik tanpa mengubah data asli ontology.
   - Peringkat relevansi bertingkat: exact match → normalized exact match → prefix match → partial match → attribute match → relationship match → fallback RDF triple match.
   - Filter kategori dinamis berdasarkan tipe entitas yang tersedia di ontology.

2. **Natural Language Search (Rule-Based)**
   - Parser berbasis aturan (regex → SPARQL) yang tetap terikat pada relasi aktual di ontology.
   - Mendukung variasi pertanyaan seperti:
     - `Siapa Pak Eka?`
     - `Mata kuliah yang diampu Pak Eka`
     - `Apa bidang keahlian Bapak Eka Indarto?`
     - `Jadwal mengajar Pak Eka`
     - `Siapa mahasiswa bimbingan [nama dosen]?`
     - `Siapa dosen pembimbing mahasiswa MahasiswaContoh1?`
     - `Tugas akhir mahasiswa MahasiswaContoh4`
     - `Jadwal hari Senin` / `Jadwal di ruangan R-102`
     - `Daftar dosen` / `Daftar mahasiswa` / `Daftar mata kuliah` / `Daftar bidang keahlian`

3. **Interactive Entity Cards & Dedicated Detail Page**
   - Hasil pencarian ditampilkan sebagai entity cards yang dapat diklik seluruh areanya.
   - Halaman detail entitas (`/entity?uri=<encodedUri>`) dengan History API (mendukung Back, Forward, Refresh, dan Deep Link).
   - Dilengkapi **Profile Header**, **Breadcrumb**, **Tab Overview + Related Entities**, **Tab Properties** (semua outgoing triples dengan link resource), dan **Tab Relationships** (relasi outgoing & incoming yang dapat diklik untuk berpindah antar entitas).

4. **SPARQL Query Workbench**
   - Editor SPARQL dengan line numbers, template query, Format, Clear, dan eksekusi query read-only (`SELECT` dan `ASK`).
   - Membatasi hasil hingga 500 baris dan menolak klausa `SERVICE`.

## Daftar REST API

- `GET /api/info` — Metadata ontology (jumlah triple, class, individual, object property, datatype property, dan daftar tipe entitas).
- `GET /api/search?q={keyword}&type={optionalType}&limit={optionalLimit}` — Global entity search, natural language search, dan fallback triple search.
- `GET /api/entity?uri={encodedUri}` — Detail lengkap entitas (validasi URI terhadap model ontology lokal; mengembalikan HTTP 404 jika tidak ditemukan).
- `GET /api/entity/relationships?uri={encodedUri}` — Relasi outgoing & incoming entitas terkait.
- `POST /api/sparql` — Eksekusi query SPARQL `SELECT` / `ASK` read-only terhadap model ontology lokal.
# SemantikInformatika
