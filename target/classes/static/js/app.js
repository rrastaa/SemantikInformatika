const $ = id => document.getElementById(id);

const state = {
    lastQuery: '',
    lastSearchResponse: null,
    activeTypeFilter: 'all',
    availableTypes: [],
    currentEntity: null,
    activeDetailTab: 'overview',
    searchAbortController: null,
    debounceTimer: null
};

const examples = {
    triples: `SELECT ?subject ?predicate ?object\nWHERE {\n  ?subject ?predicate ?object .\n}\nLIMIT 50`,
    classes: `PREFIX owl: <http://www.w3.org/2002/07/owl#>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n\nSELECT DISTINCT ?class ?label\nWHERE {\n  ?class a owl:Class .\n  OPTIONAL { ?class rdfs:label ?label }\n}\nLIMIT 100`,
    properties: `PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\nPREFIX owl: <http://www.w3.org/2002/07/owl#>\n\nSELECT DISTINCT ?property\nWHERE {\n  { ?property a owl:ObjectProperty }\n  UNION\n  { ?property a owl:DatatypeProperty }\n}\nLIMIT 100`,
    individuals: `PREFIX owl: <http://www.w3.org/2002/07/owl#>\n\nSELECT DISTINCT ?individual\nWHERE {\n  ?individual a owl:NamedIndividual .\n}\nLIMIT 100`,
    count: `SELECT (COUNT(*) AS ?totalTriples)\nWHERE {\n  ?subject ?predicate ?object .\n}`,
    relationships: `SELECT ?subject ?predicate ?object\nWHERE {\n  ?subject ?predicate ?object .\n  FILTER(isIRI(?subject) && isIRI(?object))\n}\nLIMIT 100`
};

function escapeHtml(v) {
    return String(v ?? '').replace(/[&<>"']/g, c => ({
        '&': '&amp;',
        '<': '&lt;',
        '>': '&gt;',
        '"': '&quot;',
        "'": '&#39;'
    }[c]));
}

function highlightText(text, query) {
    const safe = escapeHtml(text);
    if (!query || query.trim().length < 2) {
        return safe;
    }
    const tokens = query.trim()
        .replace(/^(bapak|pak|ibu|bu|dosen)\s+/i, '')
        .split(/\s+/)
        .filter(t => t.length >= 2)
        .map(t => t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'));
    if (!tokens.length) {
        return safe;
    }
    const regex = new RegExp(`(${tokens.join('|')})`, 'gi');
    return safe.replace(regex, '<mark class="hl">$1</mark>');
}

function renderEntityVisual(type, photoUrl, name, sizeClass = '') {
    const fallbackSvg = getEntityIconSvg(type);
    if (photoUrl) {
        const cls = ['entity-icon', sizeClass, 'has-photo'].filter(Boolean).join(' ');
        return `<div class="${cls}"><img src="${escapeHtml(photoUrl)}" alt="${escapeHtml(name || type)}" loading="lazy" onerror="this.parentElement.classList.remove('has-photo');this.remove()"></div>`;
    }
    const cls = ['entity-icon', sizeClass].filter(Boolean).join(' ');
    return `<div class="${cls}">${fallbackSvg}</div>`;
}

function getEntityIconSvg(type) {
    switch (type) {
        case 'Dosen':
            return `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/></svg>`;
        case 'Mahasiswa':
            return `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M22 10v6M2 10l10-5 10 5-10 5z"/><path d="M6 12v5c3 3 9 3 12 0v-5"/></svg>`;
        case 'MataKuliah':
        case 'MataKuliahKurikulum':
        case 'Kurikulum':
            return `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H20v20H6.5a2.5 2.5 0 0 1 0-5H20"/></svg>`;
        case 'PenyelenggaraanMataKuliah':
        case 'SemesterAkademik':
        case 'Hari':
        case 'Ujian':
            return `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect width="18" height="18" x="3" y="4" rx="2" ry="2"/><line x1="16" x2="16" y1="2" y2="6"/><line x1="8" x2="8" y1="2" y2="6"/><line x1="3" x2="21" y1="10" y2="10"/></svg>`;
        case 'BidangKeahlian':
        case 'Kompetensi':
            return `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M15 14c.2-1 .7-1.7 1.5-2.5 1-.9 1.5-2.2 1.5-3.5A6 6 0 0 0 6 8c0 1 .2 2.2 1.5 3.5.7.7 1.3 1.5 1.5 2.5"/><path d="M9 18h6"/><path d="M10 22h4"/></svg>`;
        case 'TugasAkhir':
        case 'Sertifikasi':
        case 'Akreditasi':
            return `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M14.5 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7.5L14.5 2z"/><polyline points="14 2 14 8 20 8"/><line x1="16" x2="8" y1="13" y2="13"/><line x1="16" x2="8" y1="17" y2="17"/></svg>`;
        case 'ProgramStudi':
        case 'Fakultas':
        case 'Jurusan':
        case 'Universitas':
            return `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 21h18"/><path d="M5 21V7l8-4v18"/><path d="M19 21V11l-6-4"/><path d="M9 9v.01"/><path d="M9 12v.01"/><path d="M9 15v.01"/><path d="M9 18v.01"/></svg>`;
        case 'Laboratorium':
        case 'RuangKelas':
        case 'RuangSeminar':
        case 'Ruangan':
            return `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M13 4h3a2 2 0 0 1 2 2v14"/><path d="M2 20h3"/><path d="M13 20h9"/><path d="M10 12v.01"/><path d="M13 4.562v16.157a1 1 0 0 1-1.242.97L5 20V5.562a2 2 0 0 1 1.515-1.94l4-1A2 2 0 0 1 13 4.561Z"/></svg>`;
        default:
            return `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="3"/><path d="M12 3v6"/><path d="M12 15v6"/><path d="m4.2 7.5 5.2 3"/><path d="m14.6 13.5 5.2 3"/><path d="m19.8 7.5-5.2 3"/><path d="m9.4 13.5-5.2 3"/></svg>`;
    }
}

/* ---------------- NAVIGATION & ROUTING ---------------- */

function showPanel(panelId) {
    document.querySelectorAll('.panel').forEach(p => p.classList.toggle('active', p.id === panelId));
    const navTab = panelId === 'sparql' ? 'sparql' : 'explore';
    document.querySelectorAll('[data-tab]').forEach(btn => btn.classList.toggle('active', btn.dataset.tab === navTab));
}

function navigateToExplore(push = true) {
    if (push) {
        history.pushState({ view: 'explore', q: state.lastQuery }, '', '/');
    }
    showPanel('explore');
    document.title = 'Informatika Knowledge Explorer';
}

function navigateToSparql(push = true) {
    if (push) {
        history.pushState({ view: 'sparql' }, '', '/sparql');
    }
    showPanel('sparql');
    document.title = 'SPARQL Query · Informatika Knowledge Explorer';
}

function navigateToEntity(uri, push = true) {
    if (!uri) return;
    const url = '/entity?uri=' + encodeURIComponent(uri);
    if (push) {
        history.pushState({ view: 'entity', uri }, '', url);
    }
    showPanel('entityDetail');
    loadEntityDetail(uri);
    window.scrollTo({ top: 0, behavior: 'smooth' });
}

function handleRoute() {
    const path = window.location.pathname;
    const params = new URLSearchParams(window.location.search);
    if (path === '/entity' && params.get('uri')) {
        navigateToEntity(params.get('uri'), false);
    } else if (path === '/sparql') {
        navigateToSparql(false);
    } else {
        navigateToExplore(false);
    }
}

window.addEventListener('popstate', handleRoute);

for (const tab of document.querySelectorAll('[data-tab]')) {
    tab.addEventListener('click', () => {
        if (tab.dataset.tab === 'sparql') {
            navigateToSparql(true);
        } else {
            navigateToExplore(true);
        }
    });
}

$('brandHome').addEventListener('click', e => {
    e.preventDefault();
    navigateToExplore(true);
});

$('backToSearchBtn').addEventListener('click', () => {
    if (window.history.length > 1 && state.lastSearchResponse) {
        history.back();
    } else {
        navigateToExplore(true);
    }
});

/* ---------------- ONTOLOGY METADATA & FILTERS ---------------- */

async function loadOntologyInfo() {
    try {
        const res = await fetch('/api/info');
        if (!res.ok) throw new Error('HTTP ' + res.status);
        const d = await res.json();
        $('tripleCount').textContent = Number(d.tripleCount || 0).toLocaleString('id-ID');
        $('classCount').textContent = Number(d.classCount || 0).toLocaleString('id-ID');
        $('individualCount').textContent = Number(d.individualCount || 0).toLocaleString('id-ID');
        $('objectPropCount').textContent = Number(d.objectPropertyCount || 0).toLocaleString('id-ID');
        $('dataPropCount').textContent = Number(d.datatypePropertyCount || 0).toLocaleString('id-ID');
        $('connectionStatus').textContent = '● Ontology connected';

        if (Array.isArray(d.entityTypes)) {
            state.availableTypes = d.entityTypes;
            renderTypeFilters();
        }
    } catch {
        $('tripleCount').textContent = 'Tidak tersedia';
        $('connectionStatus').textContent = '● Backend unavailable';
        $('connectionStatus').style.color = '#b42318';
    }
}

function renderTypeFilters() {
    const primaryOrder = ['Dosen', 'Mahasiswa', 'MataKuliah', 'PenyelenggaraanMataKuliah', 'TugasAkhir', 'BidangKeahlian'];
    const chips = [{ type: 'all', label: 'All', count: null }];

    const byType = new Map(state.availableTypes.map(t => [t.type, t]));
    for (const tName of primaryOrder) {
        if (byType.has(tName)) {
            chips.push(byType.get(tName));
        }
    }
    const remaining = state.availableTypes.filter(t => !primaryOrder.includes(t.type));
    if (remaining.length > 0) {
        const otherCount = remaining.reduce((acc, t) => acc + (t.count || 0), 0);
        chips.push({ type: 'other', label: 'Other', count: otherCount });
    }

    $('typeFilters').innerHTML = chips.map(c => `
        <button type="button" class="filter-chip ${state.activeTypeFilter === c.type ? 'active' : ''}" data-filter="${escapeHtml(c.type)}">
            <span>${escapeHtml(c.label)}</span>
            ${c.count != null ? `<span class="filter-count">${c.count}</span>` : ''}
        </button>
    `).join('');

    for (const btn of $('typeFilters').querySelectorAll('.filter-chip')) {
        btn.addEventListener('click', () => {
            state.activeTypeFilter = btn.dataset.filter;
            renderTypeFilters();
            if (state.lastSearchResponse) {
                renderSearchResults(state.lastSearchResponse, state.lastQuery);
            }
        });
    }
}

/* ---------------- SEARCH & ENTITY CARDS ---------------- */

function updateClearButton() {
    $('clearSearchBtn').hidden = $('keyword').value.length === 0;
}

$('keyword').addEventListener('input', () => {
    updateClearButton();
    clearTimeout(state.debounceTimer);
    const q = $('keyword').value.trim();
    if (q.length === 0) {
        state.lastQuery = '';
        state.lastSearchResponse = null;
        $('resultsTitle').textContent = 'Search results';
        $('searchMessage').textContent = 'Belum ada pencarian.';
        $('searchResults').innerHTML = '<div class="empty">Masukkan kata kunci atau pilih salah satu contoh di atas untuk mulai menjelajahi ontology.</div>';
        return;
    }
    if (q.length >= 2) {
        state.debounceTimer = setTimeout(() => executeSearch(q), 320);
    }
});

$('clearSearchBtn').addEventListener('click', () => {
    $('keyword').value = '';
    updateClearButton();
    state.lastQuery = '';
    state.lastSearchResponse = null;
    $('resultsTitle').textContent = 'Search results';
    $('searchMessage').textContent = 'Belum ada pencarian.';
    $('searchResults').innerHTML = '<div class="empty">Masukkan kata kunci atau pilih salah satu contoh di atas untuk mulai menjelajahi ontology.</div>';
    $('keyword').focus();
});

$('searchForm').addEventListener('submit', e => {
    e.preventDefault();
    clearTimeout(state.debounceTimer);
    const q = $('keyword').value.trim();
    if (q.length < 2) {
        $('searchMessage').textContent = 'Masukkan minimal 2 karakter.';
        return;
    }
    executeSearch(q);
});

for (const chip of document.querySelectorAll('.example-chip')) {
    chip.addEventListener('click', () => {
        const q = chip.dataset.query;
        $('keyword').value = q;
        updateClearButton();
        executeSearch(q);
    });
}

async function executeSearch(q) {
    if (state.searchAbortController) {
        state.searchAbortController.abort();
    }
    state.searchAbortController = new AbortController();
    state.lastQuery = q;

    const btn = $('searchButton');
    btn.disabled = true;
    $('searchMessage').textContent = 'Menjalankan pencarian...';
    $('searchResults').innerHTML = '<div class="empty">Sedang mencari data di ontology...</div>';

    try {
        const res = await fetch('/api/search?q=' + encodeURIComponent(q), {
            signal: state.searchAbortController.signal
        });
        const data = await res.json();
        if (!res.ok) {
            throw new Error(data.message || 'HTTP ' + res.status);
        }
        state.lastSearchResponse = data;
        renderSearchResults(data, q);
    } catch (err) {
        if (err.name === 'AbortError') {
            return;
        }
        $('searchMessage').textContent = 'Pencarian gagal.';
        $('searchResults').innerHTML = `<div class="error">${escapeHtml(err.message)}</div>`;
    } finally {
        btn.disabled = false;
    }
}

function filterResultsByType(results) {
    if (!Array.isArray(results) || state.activeTypeFilter === 'all') {
        return results || [];
    }
    const primaryOrder = new Set(['Dosen', 'Mahasiswa', 'MataKuliah', 'PenyelenggaraanMataKuliah', 'TugasAkhir', 'BidangKeahlian']);
    if (state.activeTypeFilter === 'other') {
        return results.filter(r => r.type && !primaryOrder.has(r.type));
    }
    return results.filter(r => r.type === state.activeTypeFilter);
}

function renderSearchResults(data, query) {
    const rawResults = data.results || [];
    const durationText = data.durationMs != null ? ` · ${Number(data.durationMs).toFixed(1)} ms` : '';

    if (data.searchType === 'keyword') {
        $('resultsTitle').textContent = 'RDF triple matches';
        $('searchMessage').textContent = `${data.count} hasil${durationText} · ${data.message}`;
        if (!rawResults.length) {
            $('searchResults').innerHTML = '<div class="empty">Tidak ditemukan data yang cocok. Coba kata kunci atau nama lain.</div>';
            return;
        }
        $('searchResults').innerHTML = rawResults.map((x, i) => `
            <article class="result">
                <div class="result-top">
                    <span class="number">TRIPLE ${i + 1}</span>
                    <span class="tag">RDF triple</span>
                </div>
                <div class="field"><span class="label">Subject</span><div class="value">${highlightText(x.subject, query)}</div></div>
                <div class="field"><span class="label">Predicate</span><div class="value">${highlightText(x.predicate, query)}</div></div>
                <div class="field"><span class="label">Object</span><div class="value">${highlightText(x.object, query)}</div></div>
            </article>
        `).join('');
        return;
    }

    const filtered = filterResultsByType(rawResults);
    $('resultsTitle').textContent = data.title || 'Search results';
    $('searchMessage').textContent = `${filtered.length} hasil${durationText} · ${data.message || ''}`;

    if (!filtered.length) {
        const filterNote = state.activeTypeFilter !== 'all'
            ? ` untuk filter kategori "${escapeHtml(state.activeTypeFilter)}"`
            : '';
        $('searchResults').innerHTML = `<div class="empty">Tidak ditemukan entitas yang cocok${filterNote}.</div>`;
        return;
    }

    $('searchResults').innerHTML = `<div class="entity-grid">${filtered.map(item => renderEntityCard(item, query)).join('')}</div>`;
    bindEntityCardClicks($('searchResults'));
}

function renderEntityCard(item, query) {
    const uri = item.uri || '';
    const name = item.name || item.courseName || 'Entitas';
    const type = item.type || 'Entity';
    const typeLabel = item.typeLabel || type;
    const subtitle = item.subtitle || typeLabel;
    const props = item.properties && typeof item.properties === 'object' ? item.properties : {};

    const extraLabels = {
        code: 'Kode',
        courseName: 'Mata kuliah',
        lecturerName: 'Dosen pengampu',
        dayName: 'Hari',
        start: 'Jam mulai',
        end: 'Jam selesai',
        roomCode: 'Ruangan',
        jumlahMahasiswa: 'Jumlah mahasiswa'
    };

    const attrEntries = [];
    for (const [k, v] of Object.entries(props)) {
        if (v !== '' && v != null) {
            attrEntries.push([k, v]);
        }
    }
    // Include NL extra fields if not already in properties
    for (const [k, label] of Object.entries(extraLabels)) {
        if (item[k] != null && item[k] !== '' && !props[label]) {
            attrEntries.push([label, item[k]]);
        }
    }

    const attrsHtml = attrEntries.slice(0, 4).map(([k, v]) => `
        <div class="card-attr-row">
            <span class="card-attr-key">${escapeHtml(k)}</span>
            <span class="card-attr-val">${highlightText(String(v), query)}</span>
        </div>
    `).join('');

    if (!uri) {
        // Non-entity aggregate result (e.g. COUNT query)
        return `
            <article class="entity-card" style="cursor:default">
                <div class="card-header">
                    <div class="entity-icon">${getEntityIconSvg(type)}</div>
                    <div class="card-title-wrap">
                        <span class="entity-type-badge">${escapeHtml(typeLabel)}</span>
                        <h3 class="card-title">${escapeHtml(name)}</h3>
                    </div>
                </div>
                ${attrsHtml ? `<div class="card-attrs">${attrsHtml}</div>` : ''}
            </article>
        `;
    }

    return `
        <article class="entity-card" role="button" tabindex="0" data-uri="${escapeHtml(uri)}" aria-label="Lihat detail ${escapeHtml(name)}">
            <div class="card-header">
                ${renderEntityVisual(type, item.photoUrl, name)}
                <div class="card-title-wrap">
                    <span class="entity-type-badge">${escapeHtml(typeLabel)}</span>
                    <h3 class="card-title">${highlightText(name, query)}</h3>
                    <div class="card-subtitle">${escapeHtml(subtitle)}</div>
                </div>
            </div>
            ${attrsHtml ? `<div class="card-attrs">${attrsHtml}</div>` : ''}
            <div class="card-footer">
                <span>Lihat detail</span>
                <span class="card-arrow">→</span>
            </div>
        </article>
    `;
}

function bindEntityCardClicks(container) {
    for (const card of container.querySelectorAll('[data-uri]')) {
        const open = () => navigateToEntity(card.dataset.uri, true);
        card.addEventListener('click', open);
        card.addEventListener('keydown', e => {
            if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                open();
            }
        });
    }
}

/* ---------------- ENTITY DETAIL PAGE ---------------- */

async function loadEntityDetail(uri) {
    $('detailBreadcrumb').innerHTML = `<a href="/" id="bcHome">Explore</a> <span>/</span> <span>Memuat...</span>`;
    $('detailContent').innerHTML = '<div class="empty">Mengambil profil entitas dari ontology lokal...</div>';

    try {
        const res = await fetch('/api/entity?uri=' + encodeURIComponent(uri));
        const data = await res.json();
        if (!res.ok || !data.entity) {
            throw new Error(data.message || 'Entitas tidak ditemukan (HTTP ' + res.status + ')');
        }
        state.currentEntity = data.entity;
        state.activeDetailTab = 'overview';
        renderEntityDetail(data.entity);
    } catch (err) {
        $('detailBreadcrumb').innerHTML = `<a href="/" id="bcHome">Explore</a> <span>/</span> <span>Tidak ditemukan</span>`;
        $('detailContent').innerHTML = `<div class="error">${escapeHtml(err.message)}</div>`;
        const bcHome = $('bcHome');
        if (bcHome) {
            bcHome.addEventListener('click', e => {
                e.preventDefault();
                navigateToExplore(true);
            });
        }
    }
}

function renderEntityDetail(entity) {
    document.title = `${entity.name} · Informatika Knowledge Explorer`;
    $('detailBreadcrumb').innerHTML = `
        <a href="/" id="bcHome">Explore</a>
        <span>/</span>
        <span>${escapeHtml(entity.primaryTypeLabel || entity.primaryType)}</span>
        <span>/</span>
        <strong>${escapeHtml(entity.name)}</strong>
    `;
    $('bcHome').addEventListener('click', e => {
        e.preventDefault();
        navigateToExplore(true);
    });

    const propCount = (entity.properties || []).length;
    const relCount = (entity.relationships || []).reduce((acc, g) => acc + (g.count || 0), 0);

    $('detailContent').innerHTML = `
        <div class="profile-card">
            <div class="profile-header">
                ${renderEntityVisual(entity.primaryType, entity.photoUrl, entity.name, 'lg')}
                <div style="min-width:0;flex:1">
                    <div class="profile-eyebrow">Entity Profile · ${escapeHtml(entity.primaryTypeLabel || entity.primaryType)}</div>
                    <h1 class="profile-title">${escapeHtml(entity.name)}</h1>
                    <div class="profile-subtitle">${escapeHtml(entity.subtitle || '')}</div>
                    <div class="uri-pill">
                        <span>${escapeHtml(entity.uri)}</span>
                        <button type="button" class="copy-uri-btn" id="copyUriBtn">Copy URI</button>
                    </div>
                </div>
            </div>
            <div class="detail-tabs" role="tablist">
                <button type="button" class="detail-tab active" data-detail-tab="overview" role="tab">Overview</button>
                <button type="button" class="detail-tab" data-detail-tab="properties" role="tab">Properties (${propCount})</button>
                <button type="button" class="detail-tab" data-detail-tab="relationships" role="tab">Relationships (${relCount})</button>
            </div>
            <div class="detail-body" id="detailTabBody"></div>
        </div>
    `;

    $('copyUriBtn').addEventListener('click', async () => {
        try {
            await navigator.clipboard.writeText(entity.uri);
            $('copyUriBtn').textContent = 'Copied!';
            setTimeout(() => {
                if ($('copyUriBtn')) $('copyUriBtn').textContent = 'Copy URI';
            }, 1500);
        } catch {
            // Clipboard fallback ignored
        }
    });

    for (const tab of $('detailContent').querySelectorAll('[data-detail-tab]')) {
        tab.addEventListener('click', () => {
            state.activeDetailTab = tab.dataset.detailTab;
            $('detailContent').querySelectorAll('[data-detail-tab]').forEach(t => t.classList.toggle('active', t === tab));
            renderDetailTabBody(entity);
        });
    }

    renderDetailTabBody(entity);
}

function renderCollapsibleCards(items, gridClass, renderCardFn, limit = 3) {
    if (!items || !items.length) return '';
    const visible = items.slice(0, limit).map(renderCardFn).join('');
    if (items.length <= limit) {
        return `<div class="${gridClass}">${visible}</div>`;
    }
    const extraCount = items.length - limit;
    const hidden = items.slice(limit).map(renderCardFn).join('');
    return `
        <div class="collapsible-cards" data-extra-count="${extraCount}">
            <div class="${gridClass}">${visible}</div>
            <div class="${gridClass} extra-cards" hidden>${hidden}</div>
            <button type="button" class="see-more-btn" aria-expanded="false">
                <span class="see-more-label">See more (${extraCount} more)</span>
                <span class="see-more-arrow" aria-hidden="true">⌄</span>
            </button>
        </div>
    `;
}

function bindSeeMoreToggles(container) {
    for (const btn of container.querySelectorAll('.see-more-btn')) {
        btn.addEventListener('click', () => {
            const wrapper = btn.closest('.collapsible-cards');
            const extra = wrapper.querySelector('.extra-cards');
            const label = btn.querySelector('.see-more-label');
            const arrow = btn.querySelector('.see-more-arrow');
            const expanded = !extra.hidden;
            extra.hidden = expanded;
            btn.setAttribute('aria-expanded', String(!expanded));
            if (expanded) {
                label.textContent = `See more (${wrapper.dataset.extraCount} more)`;
                arrow.textContent = '⌄';
            } else {
                label.textContent = 'See less';
                arrow.textContent = '⌃';
            }
        });
    }
}

function renderDetailTabBody(entity) {
    const container = $('detailTabBody');
    if (state.activeDetailTab === 'overview') {
        const overviewEntries = Object.entries(entity.overview || {});
        const overviewHtml = overviewEntries.length
            ? `<div class="overview-grid">${overviewEntries.map(([k, v]) => `
                <div class="overview-item">
                    <div class="overview-key">${escapeHtml(k)}</div>
                    <div class="overview-val">${escapeHtml(v)}</div>
                </div>
            `).join('')}</div>`
            : '';

        const sections = entity.overviewSections || [];
        const sectionsHtml = sections.map(sec => `
            <div class="overview-section">
                <div class="overview-section-head">
                    <h3>${escapeHtml(sec.title)}</h3>
                    <span class="section-count">${sec.count}</span>
                </div>
                ${renderCollapsibleCards(sec.items || [], 'overview-cards-grid', item => `
                    <button type="button" class="overview-entity-card" data-uri="${escapeHtml(item.uri)}">
                        <div class="entity-icon sm">${getEntityIconSvg(item.type)}</div>
                        <div class="overview-entity-info">
                            <span class="overview-entity-name">${escapeHtml(item.name)}</span>
                            <span class="overview-entity-sub">${escapeHtml(item.subtitle || item.typeLabel || item.type)}</span>
                        </div>
                        <span class="card-arrow">→</span>
                    </button>
                `)}
            </div>
        `).join('');

        const emptyNote = (!overviewEntries.length && !sections.length)
            ? `<div class="empty">Informasi ringkas belum tersedia dalam ontology.</div>`
            : '';

        const related = entity.relatedEntities || [];
        let relatedHtml = '';
        if (related.length) {
            const grouped = new Map();
            for (const r of related) {
                const g = r.group || 'Entitas Terhubung';
                if (!grouped.has(g)) grouped.set(g, []);
                grouped.get(g).push(r);
            }
            const groupsHtml = Array.from(grouped.entries()).map(([groupTitle, items]) => `
                <div class="related-group">
                    <div class="overview-section-head">
                        <h3>${escapeHtml(groupTitle)}</h3>
                        <span class="section-count">${items.length}</span>
                    </div>
                    ${renderCollapsibleCards(items, 'related-cards-grid', r => `
                        <button type="button" class="related-entity-card" data-uri="${escapeHtml(r.uri)}">
                            <div class="related-card-top">
                                ${renderEntityVisual(r.type, r.photoUrl, r.name, 'sm')}
                                <div class="related-card-title-wrap">
                                    <span class="related-card-type">${escapeHtml(r.typeLabel || r.type)}</span>
                                    <span class="related-card-name">${escapeHtml(r.name)}</span>
                                </div>
                                <span class="card-arrow">→</span>
                            </div>
                            <div class="related-reason-badge">${escapeHtml(r.relationLabel)}</div>
                        </button>
                    `)}
                </div>
            `).join('');

            relatedHtml = `
                <div class="related-section">
                    <div class="related-main-title">Related Entities</div>
                    ${groupsHtml}
                </div>
            `;
        }

        container.innerHTML = overviewHtml + sectionsHtml + emptyNote + relatedHtml;
        bindEntityCardClicks(container);
        bindSeeMoreToggles(container);
    } else if (state.activeDetailTab === 'properties') {
        const props = entity.properties || [];
        if (!props.length) {
            container.innerHTML = '<div class="empty">Tidak ada properti RDF ditemukan untuk entitas ini.</div>';
            return;
        }
        container.innerHTML = `
            <div class="table-wrap">
                <table>
                    <thead>
                        <tr>
                            <th>Property</th>
                            <th>Value</th>
                        </tr>
                    </thead>
                    <tbody>
                        ${props.map(p => {
                            let valHtml = '';
                            if (p.isResource && p.navigable && p.targetUri) {
                                valHtml = `<button type="button" class="prop-link" data-uri="${escapeHtml(p.targetUri)}">${escapeHtml(p.value)} →</button>
                                           <span class="uri-sub">${escapeHtml(p.targetUri)}</span>`;
                            } else if (p.isResource && p.targetUri) {
                                valHtml = `${escapeHtml(p.value)}<span class="uri-sub">${escapeHtml(p.targetUri)}</span>`;
                            } else {
                                const meta = [p.datatype, p.language].filter(Boolean).join(' · ');
                                valHtml = `${escapeHtml(p.value)}${meta ? `<span class="uri-sub">${escapeHtml(meta)}</span>` : ''}`;
                            }
                            return `
                                <tr>
                                    <td>
                                        <strong>${escapeHtml(p.predicateLabel)}</strong>
                                        <span class="uri-sub">${escapeHtml(p.predicateUri)}</span>
                                    </td>
                                    <td>${valHtml}</td>
                                </tr>
                            `;
                        }).join('')}
                    </tbody>
                </table>
            </div>
        `;
        bindEntityCardClicks(container);
    } else if (state.activeDetailTab === 'relationships') {
        const rels = entity.relationships || [];
        if (!rels.length) {
            container.innerHTML = '<div class="empty">Tidak ada relasi RDF yang terhubung dengan entitas ini.</div>';
            return;
        }
        container.innerHTML = rels.map(group => {
            const dirBadge = group.direction === 'incoming' ? ' (Incoming)' : '';
            return `
                <div class="rel-group">
                    <h3 class="rel-group-title">${escapeHtml(group.predicateLabel)}${escapeHtml(dirBadge)} · ${group.count}</h3>
                    ${renderCollapsibleCards(group.items || [], 'rel-chips-grid', item => `
                        <button type="button" class="rel-card" data-uri="${escapeHtml(item.uri)}">
                            <span class="rel-card-meta">${escapeHtml(item.typeLabel || item.type)}</span>
                            <span class="rel-card-name">${escapeHtml(item.name)}</span>
                        </button>
                    `)}
                </div>
            `;
        }).join('');
        bindEntityCardClicks(container);
        bindSeeMoreToggles(container);
    }
}

/* ---------------- SPARQL WORKBENCH (PRESERVED) ---------------- */

const editor = $('sparqlInput');

function updateLines() {
    const n = editor.value.split('\n').length;
    $('lineNumbers').innerHTML = Array.from({ length: n }, (_, i) => i + 1).join('<br>');
}

editor.addEventListener('input', updateLines);
editor.addEventListener('scroll', () => { $('lineNumbers').scrollTop = editor.scrollTop; });
updateLines();

$('queryExamples').addEventListener('change', e => {
    if (examples[e.target.value]) {
        editor.value = examples[e.target.value];
        updateLines();
    }
});

$('clearQuery').addEventListener('click', () => {
    editor.value = '';
    updateLines();
    editor.focus();
});

$('formatQuery').addEventListener('click', () => {
    editor.value = editor.value
        .replace(/[ \t]+/g, ' ')
        .replace(/\s*(WHERE|LIMIT|ORDER BY|GROUP BY|OPTIONAL|FILTER|UNION)\s*/gi, '\n$1 ')
        .trim();
    updateLines();
});

editor.addEventListener('keydown', e => {
    if (e.key === 'Tab') {
        e.preventDefault();
        const a = editor.selectionStart, b = editor.selectionEnd;
        editor.setRangeText('  ', a, b, 'end');
        updateLines();
    }
});

$('runQuery').addEventListener('click', async () => {
    const query = editor.value.trim();
    if (!query) {
        $('queryResults').innerHTML = '<div class="error" style="margin:16px">Query masih kosong.</div>';
        return;
    }
    const btn = $('runQuery');
    btn.disabled = true;
    btn.textContent = 'Running...';
    $('queryMeta').textContent = 'Query sedang dieksekusi...';
    $('queryResults').innerHTML = '<div class="empty" style="margin:16px">Apache Jena sedang menjalankan query...</div>';
    const started = performance.now();
    try {
        const response = await fetch('/api/sparql', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ query })
        });
        const data = await response.json();
        if (!response.ok) {
            throw new Error(data.message || data.error || 'Query gagal. Periksa sintaks SPARQL.');
        }
        const elapsed = data.executionTime ?? (performance.now() - started);
        $('queryMeta').textContent = `${data.type} · ${data.count ?? (data.result ? 1 : 0)} result · ${Number(elapsed).toFixed(2)} ms`;
        if (data.type === 'ASK') {
            $('queryResults').innerHTML = `<div class="ask-result"><span class="muted">ASK result</span><strong>${data.result ? 'TRUE' : 'FALSE'}</strong></div>`;
        } else if (!data.results?.length) {
            $('queryResults').innerHTML = '<div class="empty" style="margin:16px">Query berhasil, tetapi tidak ada hasil yang ditemukan.</div>';
        } else {
            const vars = data.variables || [];
            const head = vars.map(v => `<th>${escapeHtml(v)}</th>`).join('');
            const body = data.results.map(row => `<tr>${vars.map(v => `<td>${escapeHtml(row[v] ?? '')}</td>`).join('')}</tr>`).join('');
            $('queryResults').innerHTML = `<div class="table-wrap"><table><thead><tr>${head}</tr></thead><tbody>${body}</tbody></table></div>${data.truncated ? '<div class="muted" style="padding:12px 16px">Hasil dibatasi hingga 500 baris. Tambahkan LIMIT pada query untuk mengatur hasil.</div>' : ''}`;
        }
    } catch (err) {
        $('queryMeta').textContent = 'Execution failed';
        $('queryResults').innerHTML = `<div class="error" style="margin:16px">${escapeHtml(err.message)}</div>`;
    } finally {
        btn.disabled = false;
        btn.textContent = '▶ Run query';
    }
});

/* ---------------- BOOTSTRAP ---------------- */
loadOntologyInfo();
handleRoute();
