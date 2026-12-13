import { normalize } from './parse';
import type { Entry } from './parse';

// Penyimpanan lokal pustaka: daftar file hasil scan, cover/metadata (sekali cari lalu disimpan), progres tonton, dan pengaturan kontrol.
const FILES_KEY = 'v3OfflineFiles';
const META_KEY = 'v3OfflineMeta2';
const SIG_KEY = 'v3OfflineMetaSig';
const PROG_KEY = 'v3OfflineProg';
const CFG_KEY = 'v3OfflineCfg';
const PROG_EVENT = 'v3offlineprog';

const read = <T>(key: string, fallback: T): T => {
    try {
        const raw = localStorage.getItem(key);
        return raw ? JSON.parse(raw) as T : fallback;
    } catch (_) {
        return fallback;
    }
};

const write = (key: string, value: unknown) => {
    try { localStorage.setItem(key, JSON.stringify(value)); } catch (_) { return; }
};

export const loadCachedFiles = () => read<any[]>(FILES_KEY, []);
export const saveCachedFiles = (files: any[]) => write(FILES_KEY, files);

// ---- Pengaturan kontrol (bekas tab Undefined): file di bawah batas ini tidak ditampilkan di tab Movie / Series ----
export type Cfg = { minMin: number, minMb: number };
export const DEFAULT_CFG: Cfg = { minMin: 20, minMb: 200 };

export const readCfg = (): Cfg => {
    const saved = read<Partial<Cfg>>(CFG_KEY, {});
    return {
        minMin: Number.isFinite(saved.minMin) && (saved.minMin as number) >= 0 ? (saved.minMin as number) : DEFAULT_CFG.minMin,
        minMb: Number.isFinite(saved.minMb) && (saved.minMb as number) >= 0 ? (saved.minMb as number) : DEFAULT_CFG.minMb,
    };
};
export const saveCfg = (cfg: Cfg) => write(CFG_KEY, cfg);

// Durasi 0 / kosong = tidak diketahui; file seperti itu hanya dinilai dari ukurannya agar tidak salah sembunyi.
export const passesCfg = (file: { size: number, dur?: number }, cfg: Cfg): boolean => {
    if (file.size < cfg.minMb * 1048576) return false;
    if (file.dur && file.dur > 0 && file.dur < cfg.minMin * 60000) return false;
    return true;
};

// ---- Metadata dari add-on yang terpasang di Stremio (bukan daftar sendiri) ----
export type Meta = { id: string, name: string, poster: string | null, year: string | null, at: number } | { id: null, at: number };
export type AddonRef = { transportUrl: string, manifest: any };

const RETRY_MS = 3 * 24 * 3600 * 1000;
let metas = read<Record<string, Meta>>(META_KEY, {});

export const cachedMeta = (key: string): Meta | undefined => metas[key];

export const clearMetas = () => {
    metas = {};
    write(META_KEY, metas);
};

// Kalau set add-on berubah, hasil "tidak ketemu" dicoba ulang (yang sudah ketemu tetap dipakai).
export const syncAddonSignature = (addons: AddonRef[]) => {
    const sig = addons.map((a) => a.transportUrl).sort().join('|');
    let old = '';
    try { old = localStorage.getItem(SIG_KEY) || ''; } catch (_) { /* abaikan */ }
    if (sig === old) return;
    try { localStorage.setItem(SIG_KEY, sig); } catch (_) { /* abaikan */ }
    const kept: Record<string, Meta> = {};
    for (const [key, value] of Object.entries(metas)) if (value.id !== null) kept[key] = value;
    metas = kept;
    write(META_KEY, metas);
};

const json = async (url: string) => {
    const ctl = new AbortController();
    const timer = setTimeout(() => ctl.abort(), 12000);
    try {
        const res = await fetch(url, { signal: ctl.signal });
        if (!res.ok) throw new Error(String(res.status));
        return await res.json();
    } finally {
        clearTimeout(timer);
    }
};

const baseOf = (addon: AddonRef) => addon.transportUrl.replace(/\/manifest\.json.*$/, '');
const canSearch = (c: any) => (c.extra || []).some((e: any) => e.name === 'search') || (c.extraSupported || []).includes('search');
const needsExtra = (c: any) => (c.extra || []).some((e: any) => e.isRequired) || (c.extraRequired || []).length > 0;

const score = (a: string, b: string): number => {
    const grams = (t: string) => {
        const n = normalize(t);
        return new Set(Array.from(n).slice(1).map((c, i) => n[i] + c));
    };
    const x = grams(a);
    const y = grams(b);
    let n = 0;
    x.forEach((v) => { if (y.has(v)) n++; });
    return (2 * n) / (x.size + y.size || 1);
};

const rank = (entry: Entry, m: any) => score(entry.title, m.name || '') + (entry.year && String(m.releaseInfo || m.year || '').startsWith(entry.year) ? 0.25 : 0);

// Katalog tanpa pencarian (mis. katalog Netflix): unduh 3 halaman sekali per sesi lalu cocokkan di HP.
const catalogCache = new Map<string, Promise<any[]>>();
const catalogIndex = (addon: AddonRef, type: string): Promise<any[]> => {
    const cacheKey = addon.transportUrl + type;
    let hit = catalogCache.get(cacheKey);
    if (!hit) {
        const cats = (addon.manifest?.catalogs || []).filter((c: any) => c.type === type && !canSearch(c) && !needsExtra(c));
        hit = Promise.all(cats.map(async (c: any) => {
            let all: any[] = [];
            for (let page = 0; page < 3; page++) {
                const skip = all.length ? `/skip=${all.length}` : '';
                const res = await json(`${baseOf(addon)}/catalog/${type}/${encodeURIComponent(c.id)}${skip}.json`).catch(() => ({}));
                const list: any[] = res.metas || [];
                all = all.concat(list);
                if (list.length < 20) break;
            }
            return all;
        })).then((x) => x.flat());
        catalogCache.set(cacheKey, hit);
    }
    return hit;
};

const FALLBACK: AddonRef = { transportUrl: 'https://v3-cinemeta.strem.io/manifest.json', manifest: { catalogs: [{ type: 'movie', id: 'top', extra: [{ name: 'search' }] }, { type: 'series', id: 'top', extra: [{ name: 'search' }] }] } };

export const lookupMeta = async (entry: Entry, installed: AddonRef[]): Promise<Meta> => {
    const known = metas[entry.key];
    if (known && (known.id !== null || Date.now() - known.at < RETRY_MS)) return known;
    const type = entry.kind === 'series' ? 'series' : 'movie';
    const addons = installed.length ? installed : [FALLBACK];
    let best: any = null;
    let bestScore = 0.6;
    let failed = false;
    for (const addon of addons) {
        const cats = (addon.manifest?.catalogs || []).filter((c: any) => c.type === type);
        if (!cats.length) continue;
        let list: any[] = [];
        try { list = await catalogIndex(addon, type); } catch (_) { failed = true; }
        for (const c of cats.filter(canSearch)) {
            try {
                const res = await json(`${baseOf(addon)}/catalog/${type}/${encodeURIComponent(c.id)}/search=${encodeURIComponent(entry.title)}.json`);
                list = list.concat(res.metas || []);
            } catch (_) { failed = true; }
        }
        for (const m of list) {
            const s = rank(entry, m);
            if (s > bestScore) { best = m; bestScore = s; }
        }
        if (best && bestScore >= 1) break;
    }
    // Semua add-on gagal dijangkau (offline): jangan simpan sebagai "tidak ketemu".
    if (!best && failed) return { id: null, at: 0 };
    const result: Meta = best
        ? { id: best.id, name: best.name, poster: best.poster || null, year: String(best.releaseInfo || best.year || '') || null, at: Date.now() }
        : { id: null, at: Date.now() };
    metas = { ...metas, [entry.key]: result };
    write(META_KEY, metas);
    return result;
};

// ---- Progres tonton ----
export type Progress = { pos?: number, dur?: number, at?: number };

export const readProgress = (): Record<string, Progress> => read<Record<string, Progress>>(PROG_KEY, {});

export const setProgress = (path: string, patch: Progress) => {
    const all = readProgress();
    all[path] = { ...all[path], ...patch };
    write(PROG_KEY, all);
    window.dispatchEvent(new Event(PROG_EVENT));
};

export const PROGRESS_EVENT = PROG_EVENT;

export const progressRatio = (p?: Progress): number => (p && p.dur && p.dur > 0 && p.pos ? Math.min(1, Math.max(0, p.pos / p.dur)) : 0);

// Putar file lokal lewat player yang sudah ada (NativeBridge.play dengan URL loopback).
export const playFile = (file: { path: string, name: string }, title: string, art?: { background?: string | null, logo?: string | null }): boolean => {
    const native = (window as any).StremioNative;
    if (!native) return false;
    const prog = readProgress()[file.path];
    const resume = prog && prog.dur && prog.pos && prog.pos > 15000 && prog.pos < prog.dur - 60000 ? prog.pos : 0;
    const previous = (window as any).__stremioNative;
    const mine: any = {
        event: (e: any) => {
            try {
                if (e && (e.type === 'time' || e.type === 'closed')) setProgress(file.path, { pos: e.time, dur: e.duration, at: Date.now() });
            } catch (_) { /* abaikan */ }
            if (e && (e.type === 'closed' || e.type === 'error') && (window as any).__stremioNative === mine) {
                (window as any).__stremioNative = previous;
            }
            try { previous?.event?.(e); } catch (_) { /* abaikan */ }
        },
    };
    (window as any).__stremioNative = mine;
    setProgress(file.path, { at: Date.now() });
    native.play(JSON.stringify({
        url: `${window.location.origin}/localfile?p=${encodeURIComponent(file.path)}`,
        title,
        background: art?.background || '',
        logo: art?.logo || '',
        startMs: resume,
    }));
    return true;
};

// ---- Info lengkap untuk halaman detail (background, logo, deskripsi, trailer, rating IMDb, ...) dari add-on terpasang ----
export type FullMeta = {
    id: string,
    name: string,
    background: string | null,
    logo: string | null,
    poster: string | null,
    description: string,
    runtime: string,
    imdbRating: string,
    imdbId: string | null,
    releaseInfo: string,
    genres: string[],
    cast: string[],
    trailer: string | null,
    videos: any[],
};

const hasMetaResource = (addon: AddonRef, type: string, id: string): boolean => {
    const m = addon.manifest || {};
    const res = (m.resources || []).find((r: any) => r === 'meta' || r?.name === 'meta');
    if (!res) return false;
    const types: string[] = (typeof res === 'object' && res.types) || m.types || [];
    if (types.length && !types.includes(type)) return false;
    const prefixes: string[] = (typeof res === 'object' && res.idPrefixes) || m.idPrefixes || [];
    return !prefixes.length || prefixes.some((p) => id.startsWith(p));
};

const toFull = (m: any): FullMeta => {
    const yt = m.trailerStreams?.[0]?.ytId || m.trailers?.find((t: any) => t?.source)?.source || null;
    const imdbId = m.imdb_id || (String(m.id || '').startsWith('tt') ? m.id : null);
    return {
        id: m.id,
        name: m.name || '',
        background: m.background || null,
        logo: m.logo || null,
        poster: m.poster || null,
        description: m.description || '',
        runtime: m.runtime || '',
        imdbRating: m.imdbRating || '',
        imdbId,
        releaseInfo: String(m.releaseInfo || m.year || ''),
        genres: m.genres || (m.links || []).filter((l: any) => l.category === 'Genres').map((l: any) => l.name) || [],
        cast: m.cast || (m.links || []).filter((l: any) => l.category === 'Cast').map((l: any) => l.name) || [],
        trailer: yt ? `https://www.youtube.com/watch?v=${yt}` : null,
        videos: m.videos || [],
    };
};

const fullCache = new Map<string, Promise<FullMeta | null>>();

export const fetchFullMeta = (id: string, kind: 'movie' | 'series', installed: AddonRef[]): Promise<FullMeta | null> => {
    const cacheKey = kind + ':' + id;
    let hit = fullCache.get(cacheKey);
    if (!hit) {
        hit = (async () => {
            const sources = installed.filter((a) => hasMetaResource(a, kind, id)).map(baseOf);
            if (id.startsWith('tt')) sources.push('https://v3-cinemeta.strem.io');
            for (const base of Array.from(new Set(sources))) {
                try {
                    const res = await json(`${base}/meta/${kind}/${encodeURIComponent(id)}.json`);
                    if (res?.meta?.name) return toFull(res.meta);
                } catch (_) { /* coba sumber berikutnya */ }
            }
            return null;
        })();
        fullCache.set(cacheKey, hit);
        hit.then((v) => { if (!v) fullCache.delete(cacheKey); });
    }
    return hit;
};
