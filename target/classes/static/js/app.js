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

const EMPTY_BOX = 'rounded-2xl border border-dashed border-slate-300 bg-white px-6 py-10 text-center text-sm text-slate-500';
const ERROR_BOX = 'rounded-xl border border-red-200 bg-red-50 px-5 py-4 text-sm leading-relaxed text-red-700 whitespace-pre-wrap';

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

function renderEntityVisual(type, photoUrl, name, size = 'md', onDark = false) {
    const fallbackSvg = getEntityIconSvg(type);
    const dims = size === 'lg'
        ? (photoUrl ? 'h-20 w-20 rounded-2xl' : 'h-14 w-14 rounded-2xl')
        : size === 'sm'
            ? 'h-9 w-9 rounded-xl'
            : 'h-11 w-11 rounded-xl';
    const baseStyle = onDark
        ? 'bg-white/15 text-white ring-1 ring-white/25'
        : 'bg-navy-50 text-navy-800 ring-1 ring-navy-100';

    if (photoUrl) {
        const photoBg = onDark
            ? 'bg-white ring-2 ring-white/40 shadow-md'
            : 'bg-slate-100 ring-1 ring-slate-200';
        const fallbackCls = onDark ? 'bg-white/15 text-white ring-1 ring-white/25' : 'bg-navy-50 text-navy-800 ring-1 ring-navy-100';
        return `<div class="shrink-0 overflow-hidden flex items-center justify-center ${dims} ${photoBg}" data-fallback-cls="${fallbackCls}"><img src="${escapeHtml(photoUrl)}" alt="${escapeHtml(name || type)}" loading="lazy" class="h-full w-full object-cover" onerror="const p=this.parentElement;p.className='shrink-0 overflow-hidden flex items-center justify-center ${dims} '+p.dataset.fallbackCls;p.innerHTML=decodeURIComponent('${encodeURIComponent(fallbackSvg)}')"></div>`;
    }
    return `<div class="shrink-0 overflow-hidden flex items-center justify-center ${dims} ${baseStyle}">${fallbackSvg}</div>`;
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
        case 'Gedung':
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

function updateNavStyles(activeTab) {
    for (const btn of document.querySelectorAll('[data-tab]')) {
        const isActive = btn.dataset.tab === activeTab;
        btn.classList.toggle('active', isActive);
        if (isActive) {
            btn.className = 'nav-tab active flex-1 rounded-lg bg-navy-900 px-4 py-2 text-xs font-semibold text-white shadow-xs transition sm:flex-initial';
        } else {
            btn.className = 'nav-tab flex-1 rounded-lg px-4 py-2 text-xs font-semibold text-slate-600 transition hover:bg-white hover:text-navy-900 sm:flex-initial';
        }
    }
}

function showPanel(panelId) {
    document.querySelectorAll('.panel').forEach(p => p.classList.toggle('active', p.id === panelId));
    const navTab = panelId === 'sparql' ? 'sparql' : 'explore';
    updateNavStyles(navTab);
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
        const statusEl = $('connectionStatus');
        statusEl.textContent = '● Backend unavailable';
        statusEl.className = 'order-2 hidden items-center gap-1.5 rounded-full border border-red-200 bg-red-50 px-3 py-1.5 text-[11px] font-semibold text-red-700 sm:order-3 sm:inline-flex';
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

    $('typeFilters').innerHTML = chips.map(c => {
        const active = state.activeTypeFilter === c.type;
        const cls = active
            ? 'filter-chip active inline-flex items-center gap-1.5 rounded-xl border border-navy-900 bg-navy-900 px-3.5 py-2 text-xs font-semibold text-white shadow-xs transition'
            : 'filter-chip inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-xs font-semibold text-slate-600 transition hover:border-navy-300 hover:bg-navy-50 hover:text-navy-900';
        const countCls = active ? 'text-[11px] text-navy-200' : 'text-[11px] text-slate-400';
        return `
            <button type="button" class="${cls}" data-filter="${escapeHtml(c.type)}">
                <span>${escapeHtml(c.label)}</span>
                ${c.count != null ? `<span class="${countCls}">${c.count}</span>` : ''}
            </button>
        `;
    }).join('');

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
        $('searchResults').innerHTML = `<div class="${EMPTY_BOX}">Masukkan kata kunci atau pilih salah satu contoh di atas untuk mulai menjelajahi ontology.</div>`;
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
    $('searchResults').innerHTML = `<div class="${EMPTY_BOX}">Masukkan kata kunci atau pilih salah satu contoh di atas untuk mulai menjelajahi ontology.</div>`;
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
    $('searchResults').innerHTML = `<div class="${EMPTY_BOX}">Sedang mencari data di ontology...</div>`;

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
        $('searchResults').innerHTML = `<div class="${ERROR_BOX}">${escapeHtml(err.message)}</div>`;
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
            $('searchResults').innerHTML = `<div class="${EMPTY_BOX}">Tidak ditemukan data yang cocok. Coba kata kunci atau nama lain.</div>`;
            return;
        }
        $('searchResults').innerHTML = `<div class="space-y-3">${rawResults.map((x, i) => `
            <article class="rounded-2xl border border-slate-200 bg-white p-5 shadow-xs">
                <div class="mb-3 flex items-center justify-between">
                    <span class="text-[11px] font-bold tracking-wider text-navy-800">TRIPLE ${i + 1}</span>
                    <span class="rounded-full bg-navy-50 px-2.5 py-0.5 text-[10px] font-semibold text-navy-800">RDF triple</span>
                </div>
                <div class="space-y-2 text-xs">
                    <div><span class="block text-[10px] font-bold uppercase tracking-wider text-slate-400">Subject</span><div class="mt-0.5 break-words text-navy-900">${highlightText(x.subject, query)}</div></div>
                    <div><span class="block text-[10px] font-bold uppercase tracking-wider text-slate-400">Predicate</span><div class="mt-0.5 break-words text-slate-700">${highlightText(x.predicate, query)}</div></div>
                    <div><span class="block text-[10px] font-bold uppercase tracking-wider text-slate-400">Object</span><div class="mt-0.5 break-words text-slate-700">${highlightText(x.object, query)}</div></div>
                </div>
            </article>
        `).join('')}</div>`;
        return;
    }

    const filtered = filterResultsByType(rawResults);
    $('resultsTitle').textContent = data.title || 'Search results';
    $('searchMessage').textContent = `${filtered.length} hasil${durationText} · ${data.message || ''}`;

    if (!filtered.length) {
        const filterNote = state.activeTypeFilter !== 'all'
            ? ` untuk filter kategori "${escapeHtml(state.activeTypeFilter)}"`
            : '';
        $('searchResults').innerHTML = `<div class="${EMPTY_BOX}">Tidak ditemukan entitas yang cocok${filterNote}.</div>`;
        return;
    }

    $('searchResults').innerHTML = `<div class="grid grid-cols-1 gap-4 md:grid-cols-2 lg:grid-cols-3">${filtered.map(item => renderEntityCard(item, query)).join('')}</div>`;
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
    for (const [k, label] of Object.entries(extraLabels)) {
        if (item[k] != null && item[k] !== '' && !props[label]) {
            attrEntries.push([label, item[k]]);
        }
    }

    const attrsHtml = attrEntries.slice(0, 4).map(([k, v]) => `
        <div class="flex items-start justify-between gap-3 text-xs leading-relaxed">
            <span class="shrink-0 text-slate-500">${escapeHtml(k)}</span>
            <span class="text-right font-medium text-navy-900 break-words">${highlightText(String(v), query)}</span>
        </div>
    `).join('');

    if (!uri) {
        return `
            <article class="flex flex-col gap-3.5 rounded-2xl border border-slate-200 bg-white p-5 shadow-xs">
                <div class="flex items-start gap-3.5">
                    ${renderEntityVisual(type, null, name, 'md', false)}
                    <div class="min-w-0 flex-1">
                        <span class="inline-block rounded-full bg-navy-50 px-2.5 py-0.5 text-[11px] font-semibold text-navy-800">${escapeHtml(typeLabel)}</span>
                        <h3 class="mt-1.5 text-base font-bold leading-snug text-navy-900 break-words">${escapeHtml(name)}</h3>
                    </div>
                </div>
                ${attrsHtml ? `<div class="space-y-1.5 border-t border-slate-100 pt-3">${attrsHtml}</div>` : ''}
            </article>
        `;
    }

    return `
        <article class="group flex cursor-pointer flex-col gap-3.5 rounded-2xl border border-slate-200 bg-white p-5 shadow-xs outline-none transition duration-150 hover:-translate-y-0.5 hover:border-navy-400 hover:shadow-md focus-visible:ring-2 focus-visible:ring-navy-700" role="button" tabindex="0" data-uri="${escapeHtml(uri)}" aria-label="Lihat detail ${escapeHtml(name)}">
            <div class="flex items-start gap-3.5">
                ${renderEntityVisual(type, item.photoUrl, name, 'md', false)}
                <div class="min-w-0 flex-1">
                    <span class="inline-block rounded-full bg-navy-50 px-2.5 py-0.5 text-[11px] font-semibold text-navy-800">${escapeHtml(typeLabel)}</span>
                    <h3 class="mt-1.5 text-base font-bold leading-snug text-navy-900 break-words">${highlightText(name, query)}</h3>
                    <div class="mt-0.5 text-xs text-slate-500">${escapeHtml(subtitle)}</div>
                </div>
            </div>
            ${attrsHtml ? `<div class="space-y-1.5 border-t border-slate-100 pt-3">${attrsHtml}</div>` : ''}
            <div class="mt-auto flex items-center justify-between pt-1 text-xs font-semibold text-navy-800">
                <span>Lihat detail</span>
                <span class="transition-transform duration-150 group-hover:translate-x-1">→</span>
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
    $('detailBreadcrumb').innerHTML = `<a href="/" id="bcHome" class="font-semibold text-navy-800 hover:underline">Explore</a> <span>/</span> <span>Memuat...</span>`;
    $('detailContent').innerHTML = `<div class="${EMPTY_BOX}">Mengambil profil entitas dari ontology lokal...</div>`;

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
        $('detailBreadcrumb').innerHTML = `<a href="/" id="bcHome" class="font-semibold text-navy-800 hover:underline">Explore</a> <span>/</span> <span>Tidak ditemukan</span>`;
        $('detailContent').innerHTML = `<div class="${ERROR_BOX}">${escapeHtml(err.message)}</div>`;
        const bcHome = $('bcHome');
        if (bcHome) {
            bcHome.addEventListener('click', e => {
                e.preventDefault();
                navigateToExplore(true);
            });
        }
    }
}

function getEntityHeaderTheme(type) {
    switch (type) {
        case 'Dosen':
            return {
                bg: 'bg-gradient-to-r from-navy-950 via-navy-900 to-blue-800',
                eyebrow: 'text-blue-200',
                subtitle: 'text-blue-100/90'
            };
        case 'Mahasiswa':
            return {
                bg: 'bg-gradient-to-r from-teal-950 via-teal-900 to-emerald-800',
                eyebrow: 'text-teal-200',
                subtitle: 'text-teal-100/90'
            };
        case 'MataKuliah':
        case 'MataKuliahKurikulum':
        case 'Kurikulum':
            return {
                bg: 'bg-gradient-to-r from-indigo-950 via-indigo-900 to-violet-800',
                eyebrow: 'text-indigo-200',
                subtitle: 'text-indigo-100/90'
            };
        case 'PenyelenggaraanMataKuliah':
        case 'SemesterAkademik':
        case 'Hari':
        case 'Ujian':
            return {
                bg: 'bg-gradient-to-r from-slate-900 via-sky-900 to-cyan-800',
                eyebrow: 'text-sky-200',
                subtitle: 'text-sky-100/90'
            };
        case 'RuangKelas':
        case 'RuangSeminar':
        case 'Ruangan':
        case 'Laboratorium':
            return {
                bg: 'bg-gradient-to-r from-stone-900 via-amber-900 to-orange-800',
                eyebrow: 'text-amber-200',
                subtitle: 'text-amber-100/90'
            };
        case 'Gedung':
            return {
                bg: 'bg-gradient-to-r from-slate-950 via-slate-800 to-zinc-800',
                eyebrow: 'text-slate-300',
                subtitle: 'text-slate-200/90'
            };
        case 'BidangKeahlian':
        case 'Kompetensi':
            return {
                bg: 'bg-gradient-to-r from-purple-950 via-purple-900 to-fuchsia-900',
                eyebrow: 'text-purple-200',
                subtitle: 'text-purple-100/90'
            };
        case 'TugasAkhir':
        case 'Sertifikasi':
        case 'Akreditasi':
            return {
                bg: 'bg-gradient-to-r from-rose-950 via-rose-900 to-red-900',
                eyebrow: 'text-rose-200',
                subtitle: 'text-rose-100/90'
            };
        case 'ProgramStudi':
        case 'Fakultas':
        case 'Jurusan':
        case 'Universitas':
            return {
                bg: 'bg-gradient-to-r from-emerald-950 via-green-900 to-teal-900',
                eyebrow: 'text-emerald-200',
                subtitle: 'text-emerald-100/90'
            };
        default:
            return {
                bg: 'bg-gradient-to-r from-slate-900 via-navy-900 to-slate-800',
                eyebrow: 'text-slate-200',
                subtitle: 'text-slate-100/90'
            };
    }
}

function renderEntityDetail(entity) {
    document.title = `${entity.name} · Informatika Knowledge Explorer`;
    $('detailBreadcrumb').innerHTML = `
        <a href="/" id="bcHome" class="font-semibold text-navy-800 hover:underline">Explore</a>
        <span>/</span>
        <span>${escapeHtml(entity.primaryTypeLabel || entity.primaryType)}</span>
        <span>/</span>
        <strong class="font-semibold text-navy-900">${escapeHtml(entity.name)}</strong>
    `;
    $('bcHome').addEventListener('click', e => {
        e.preventDefault();
        navigateToExplore(true);
    });

    const propCount = (entity.properties || []).length;
    const relCount = (entity.relationships || []).reduce((acc, g) => acc + (g.count || 0), 0);
    const theme = getEntityHeaderTheme(entity.primaryType);

    $('detailContent').innerHTML = `
        <div class="overflow-hidden rounded-3xl border border-slate-200 bg-white shadow-md">
            <div class="${theme.bg} px-6 py-7 text-white sm:px-8">
                <div class="flex flex-col items-start gap-5 sm:flex-row sm:items-center">
                    ${renderEntityVisual(entity.primaryType, entity.photoUrl, entity.name, 'lg', true)}
                    <div class="min-w-0 flex-1">
                        <div class="text-[11px] font-bold uppercase tracking-widest ${theme.eyebrow}">
                            Entity Profile · ${escapeHtml(entity.primaryTypeLabel || entity.primaryType)}
                        </div>
                        <h1 class="mt-1.5 text-2xl font-extrabold tracking-tight text-white break-words sm:text-3xl">${escapeHtml(entity.name)}</h1>
                        ${entity.subtitle ? `<div class="mt-1 text-sm ${theme.subtitle}">${escapeHtml(entity.subtitle)}</div>` : ''}
                        <div class="mt-3.5 inline-flex max-w-full flex-wrap items-center gap-2 rounded-xl border border-white/15 bg-white/10 px-3 py-1.5 font-mono text-[11px] text-white/90 backdrop-blur-xs">
                            <span class="break-all">${escapeHtml(entity.uri)}</span>
                            <button type="button" id="copyUriBtn" class="rounded-lg border border-white/25 bg-white/15 px-2.5 py-0.5 text-[11px] font-semibold text-white transition hover:bg-white hover:text-navy-900">Copy URI</button>
                        </div>
                    </div>
                </div>
            </div>

            <div class="flex gap-1 overflow-x-auto border-b border-slate-200 bg-slate-50/70 px-4 sm:px-7" role="tablist">
                <button type="button" class="detail-tab whitespace-nowrap border-b-2 border-navy-900 px-4 py-3.5 text-xs font-bold text-navy-900 transition" data-detail-tab="overview" role="tab">Overview</button>
                <button type="button" class="detail-tab whitespace-nowrap border-b-2 border-transparent px-4 py-3.5 text-xs font-semibold text-slate-500 transition hover:text-navy-900" data-detail-tab="properties" role="tab">Properties (${propCount})</button>
                <button type="button" class="detail-tab whitespace-nowrap border-b-2 border-transparent px-4 py-3.5 text-xs font-semibold text-slate-500 transition hover:text-navy-900" data-detail-tab="relationships" role="tab">Relationships (${relCount})</button>
            </div>

            <div id="detailTabBody" class="p-6 sm:p-8"></div>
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
            $('detailContent').querySelectorAll('[data-detail-tab]').forEach(t => {
                const active = t === tab;
                t.className = active
                    ? 'detail-tab whitespace-nowrap border-b-2 border-navy-900 px-4 py-3.5 text-xs font-bold text-navy-900 transition'
                    : 'detail-tab whitespace-nowrap border-b-2 border-transparent px-4 py-3.5 text-xs font-semibold text-slate-500 transition hover:text-navy-900';
            });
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
            <div class="${gridClass} extra-cards mt-3" hidden>${hidden}</div>
            <button type="button" class="see-more-btn mt-3 inline-flex items-center gap-1.5 rounded-full border border-navy-200 bg-navy-50 px-3.5 py-1.5 text-xs font-semibold text-navy-900 transition hover:border-navy-400 hover:bg-navy-100" aria-expanded="false">
                <span class="see-more-label">See more (${extraCount} more)</span>
                <span class="see-more-arrow text-sm leading-none" aria-hidden="true">⌄</span>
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
            ? `<div class="grid grid-cols-1 gap-3.5 sm:grid-cols-2 lg:grid-cols-3">${overviewEntries.map(([k, v]) => `
                <div class="rounded-xl border border-slate-200/90 bg-slate-50/70 px-4 py-3.5">
                    <div class="text-[11px] font-bold uppercase tracking-wider text-slate-400">${escapeHtml(k)}</div>
                    <div class="mt-1 text-sm font-semibold leading-relaxed text-navy-900 break-words">${escapeHtml(v)}</div>
                </div>
            `).join('')}</div>`
            : '';

        const sections = entity.overviewSections || [];
        const sectionsHtml = sections.map(sec => `
            <div class="mt-7">
                <div class="mb-3 flex items-center gap-2">
                    <h3 class="text-xs font-bold uppercase tracking-wider text-slate-500">${escapeHtml(sec.title)}</h3>
                    <span class="rounded-full bg-navy-50 px-2.5 py-0.5 text-[11px] font-bold text-navy-800">${sec.count}</span>
                </div>
                ${renderCollapsibleCards(sec.items || [], 'grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3', item => `
                    <button type="button" class="group flex items-center gap-3 rounded-xl border border-slate-200 bg-white px-4 py-3.5 text-left shadow-2xs transition hover:-translate-y-0.5 hover:border-navy-400 hover:shadow-md" data-uri="${escapeHtml(item.uri)}">
                        ${renderEntityVisual(item.type, item.photoUrl, item.name, 'sm', false)}
                        <div class="min-w-0 flex-1">
                            <span class="block text-sm font-bold leading-snug text-navy-900 break-words">${escapeHtml(item.name)}</span>
                            <span class="mt-0.5 block text-xs text-slate-500 break-words">${escapeHtml(item.subtitle || item.typeLabel || item.type)}</span>
                        </div>
                        <span class="text-slate-400 transition-transform group-hover:translate-x-1 group-hover:text-navy-800">→</span>
                    </button>
                `)}
            </div>
        `).join('');

        const emptyNote = (!overviewEntries.length && !sections.length)
            ? `<div class="${EMPTY_BOX}">Informasi ringkas belum tersedia dalam ontology.</div>`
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
                <div class="mt-5 first:mt-0">
                    <div class="mb-3 flex items-center gap-2">
                        <h3 class="text-xs font-bold uppercase tracking-wider text-slate-500">${escapeHtml(groupTitle)}</h3>
                        <span class="rounded-full bg-navy-50 px-2.5 py-0.5 text-[11px] font-bold text-navy-800">${items.length}</span>
                    </div>
                    ${renderCollapsibleCards(items, 'grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3', r => `
                        <button type="button" class="group flex flex-col gap-3 rounded-2xl border border-slate-200 bg-white p-4 text-left shadow-2xs transition hover:-translate-y-0.5 hover:border-navy-400 hover:shadow-md" data-uri="${escapeHtml(r.uri)}">
                            <div class="flex items-start gap-3">
                                ${renderEntityVisual(r.type, r.photoUrl, r.name, 'sm', false)}
                                <div class="min-w-0 flex-1">
                                    <span class="block text-[11px] font-semibold text-navy-700">${escapeHtml(r.typeLabel || r.type)}</span>
                                    <span class="mt-0.5 block text-sm font-bold leading-snug text-navy-900 break-words">${escapeHtml(r.name)}</span>
                                </div>
                                <span class="text-slate-400 transition-transform group-hover:translate-x-1 group-hover:text-navy-800">→</span>
                            </div>
                            <div class="self-start rounded-full bg-slate-100 px-2.5 py-1 text-[11px] font-medium text-slate-600">${escapeHtml(r.relationLabel)}</div>
                        </button>
                    `)}
                </div>
            `).join('');

            relatedHtml = `
                <div class="mt-8 border-t border-slate-200 pt-6">
                    <div class="mb-4 text-base font-extrabold tracking-tight text-navy-900">Related Entities</div>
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
            container.innerHTML = `<div class="${EMPTY_BOX}">Tidak ada properti RDF ditemukan untuk entitas ini.</div>`;
            return;
        }
        container.innerHTML = `
            <div class="overflow-x-auto rounded-2xl border border-slate-200">
                <table class="min-w-[520px] w-full border-collapse text-left text-sm">
                    <thead>
                        <tr class="border-b border-slate-200 bg-navy-50/70">
                            <th class="px-4 py-3 text-[11px] font-bold uppercase tracking-wider text-navy-800">Property</th>
                            <th class="px-4 py-3 text-[11px] font-bold uppercase tracking-wider text-navy-800">Value</th>
                        </tr>
                    </thead>
                    <tbody class="divide-y divide-slate-100 bg-white">
                        ${props.map(p => {
                            let valHtml = '';
                            if (p.isResource && p.navigable && p.targetUri) {
                                valHtml = `<button type="button" class="text-left font-semibold text-navy-800 hover:underline" data-uri="${escapeHtml(p.targetUri)}">${escapeHtml(p.value)} →</button>
                                           <span class="mt-0.5 block font-mono text-[11px] text-slate-400 break-all">${escapeHtml(p.targetUri)}</span>`;
                            } else if (p.isResource && p.targetUri) {
                                valHtml = `<span class="text-navy-900">${escapeHtml(p.value)}</span><span class="mt-0.5 block font-mono text-[11px] text-slate-400 break-all">${escapeHtml(p.targetUri)}</span>`;
                            } else {
                                const meta = [p.datatype, p.language].filter(Boolean).join(' · ');
                                valHtml = `<span class="text-navy-900 break-words">${escapeHtml(p.value)}</span>${meta ? `<span class="mt-0.5 block font-mono text-[11px] text-slate-400">${escapeHtml(meta)}</span>` : ''}`;
                            }
                            return `
                                <tr class="transition hover:bg-slate-50/80">
                                    <td class="px-4 py-3.5 align-top">
                                        <strong class="font-semibold text-navy-900">${escapeHtml(p.predicateLabel)}</strong>
                                        <span class="mt-0.5 block font-mono text-[11px] text-slate-400 break-all">${escapeHtml(p.predicateUri)}</span>
                                    </td>
                                    <td class="px-4 py-3.5 align-top">${valHtml}</td>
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
            container.innerHTML = `<div class="${EMPTY_BOX}">Tidak ada relasi RDF yang terhubung dengan entitas ini.</div>`;
            return;
        }
        container.innerHTML = `<div class="space-y-6">${rels.map(group => {
            const dirBadge = group.direction === 'incoming' ? ' (Incoming)' : '';
            return `
                <div>
                    <div class="mb-3 flex items-center gap-2">
                        <h3 class="text-xs font-bold uppercase tracking-wider text-slate-500">${escapeHtml(group.predicateLabel)}${escapeHtml(dirBadge)}</h3>
                        <span class="rounded-full bg-navy-50 px-2.5 py-0.5 text-[11px] font-bold text-navy-800">${group.count}</span>
                    </div>
                    ${renderCollapsibleCards(group.items || [], 'grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3', item => `
                        <button type="button" class="group flex items-center gap-3 rounded-xl border border-slate-200 bg-white px-4 py-3.5 text-left shadow-2xs transition hover:-translate-y-0.5 hover:border-navy-400 hover:shadow-md" data-uri="${escapeHtml(item.uri)}">
                            ${renderEntityVisual(item.type, item.photoUrl, item.name, 'sm', false)}
                            <div class="min-w-0 flex-1">
                                <span class="block text-[11px] font-semibold text-navy-700">${escapeHtml(item.typeLabel || item.type)}</span>
                                <span class="mt-0.5 block text-sm font-bold leading-snug text-navy-900 break-words">${escapeHtml(item.name)}</span>
                            </div>
                            <span class="text-slate-400 transition-transform group-hover:translate-x-1 group-hover:text-navy-800">→</span>
                        </button>
                    `)}
                </div>
            `;
        }).join('')}</div>`;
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
        $('queryResults').innerHTML = `<div class="m-4 ${ERROR_BOX}">Query masih kosong.</div>`;
        return;
    }
    const btn = $('runQuery');
    btn.disabled = true;
    btn.textContent = 'Running...';
    $('queryMeta').textContent = 'Query sedang dieksekusi...';
    $('queryResults').innerHTML = `<div class="m-4 ${EMPTY_BOX}">Apache Jena sedang menjalankan query...</div>`;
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
            $('queryResults').innerHTML = `<div class="px-6 py-8 text-center"><span class="text-xs font-semibold uppercase tracking-wider text-slate-400">ASK result</span><strong class="mt-2 block text-3xl font-black text-navy-900">${data.result ? 'TRUE' : 'FALSE'}</strong></div>`;
        } else if (!data.results?.length) {
            $('queryResults').innerHTML = `<div class="m-4 ${EMPTY_BOX}">Query berhasil, tetapi tidak ada hasil yang ditemukan.</div>`;
        } else {
            const vars = data.variables || [];
            const head = vars.map(v => `<th class="px-4 py-3 text-[11px] font-bold uppercase tracking-wider text-navy-800 whitespace-nowrap">${escapeHtml(v)}</th>`).join('');
            const body = data.results.map(row => `<tr class="transition hover:bg-slate-50/80">${vars.map(v => `<td class="px-4 py-3 align-top text-xs leading-relaxed text-navy-900 max-w-md break-words">${escapeHtml(row[v] ?? '')}</td>`).join('')}</tr>`).join('');
            $('queryResults').innerHTML = `<div class="overflow-x-auto"><table class="min-w-[500px] w-full border-collapse text-left"><thead><tr class="border-b border-slate-200 bg-navy-50/70">${head}</tr></thead><tbody class="divide-y divide-slate-100 bg-white">${body}</tbody></table></div>${data.truncated ? '<div class="border-t border-slate-100 px-5 py-3 text-xs text-slate-500">Hasil dibatasi hingga 500 baris. Tambahkan LIMIT pada query untuk mengatur hasil.</div>' : ''}`;
        }
    } catch (err) {
        $('queryMeta').textContent = 'Execution failed';
        $('queryResults').innerHTML = `<div class="m-4 ${ERROR_BOX}">${escapeHtml(err.message)}</div>`;
    } finally {
        btn.disabled = false;
        btn.textContent = '▶ Run query';
    }
});

/* ---------------- BOOTSTRAP ---------------- */
loadOntologyInfo();
handleRoute();
