import { useEffect, useState } from 'react';

// Daftar "Unduhan": magnet yang disimpan lewat geser-kanan di daftar stream / tab Ext.
export type UnduhanItem = {
    id: string,
    title: string,
    description: string,
    magnet: string,
    source: string,
    addedAt: number,
    fileIdx?: number | null,
};

const KEY = 'v3Unduhan';
const EVENT = 'v3unduhan';

const read = (): UnduhanItem[] => {
    try {
        const parsed = JSON.parse(localStorage.getItem(KEY) || '[]');
        return Array.isArray(parsed) ? parsed : [];
    } catch (_) {
        return [];
    }
};

const write = (items: UnduhanItem[]) => {
    try {
        localStorage.setItem(KEY, JSON.stringify(items));
    } catch (_) {
        // penyimpanan penuh / diblokir: abaikan
    }
    window.dispatchEvent(new Event(EVENT));
};

export const magnetHash = (magnet: string): string => {
    const match = /xt=urn:btih:([^&]+)/i.exec(magnet);
    return match ? match[1].toLowerCase() : magnet;
};

// Kunci penanda sebuah item: hash torrent, id (hash + file) dan nama baris Ext ("n:nama"). Dipakai untuk sorotan hijau & anti dobel.
const keysOf = (item: { id?: string, magnet: string, description?: string }): string[] => {
    const keys = [magnetHash(item.magnet)];
    if (item.id) keys.push(item.id.toLowerCase());
    const first = String(item.description || '').split('\n')[0];
    if (first) keys.push('n:' + first);
    return keys;
};

export const MAX_ANTREAN = 10;

export type AddResult = 'added' | 'duplicate' | 'full';

// Item baru masuk di paling BAWAH antrean; Download Manager mengambil yang paling ATAS.
// Magnet yang sudah ada di antrean atau sedang diunduh DITOLAK (satu saja, tanpa dobel).
export const addUnduhan = (item: Omit<UnduhanItem, 'id' | 'addedAt'>): AddResult => {
    // Satu torrent bisa berisi banyak episode: id = hash + indeks file supaya tidak saling menimpa.
    const id = magnetHash(item.magnet) + (item.fileIdx !== undefined && item.fileIdx !== null ? ':' + item.fileIdx : '');
    const items = read();
    if (items.some((existing) => existing.id.toLowerCase() === id.toLowerCase())) return 'duplicate';
    if (nativeKeys().has(id.toLowerCase())) return 'duplicate';
    // Batas total antrean (menunggu + sedang diunduh) = 10.
    if (items.length + nativeActiveCount() >= MAX_ANTREAN) return 'full';
    items.push({ ...item, id, addedAt: Date.now() });
    write(items);
    return 'added';
};

export const removeUnduhan = (id: string) => {
    write(read().filter((item) => item.id !== id));
};

// Hapus banyak item antrean sekaligus (satu kali tulis, satu kali pembaruan UI).
export const removeUnduhanMany = (ids: string[]) => {
    const drop = new Set(ids);
    write(read().filter((item) => !drop.has(item.id)));
};

export const useUnduhan = (): UnduhanItem[] => {
    const [items, setItems] = useState<UnduhanItem[]>(read);
    useEffect(() => {
        const update = () => setItems(read());
        window.addEventListener(EVENT, update);
        window.addEventListener('storage', update);
        return () => {
            window.removeEventListener(EVENT, update);
            window.removeEventListener('storage', update);
        };
    }, []);
    return items;
};

// Kunci item yang masih di antrean UI (menunggu giliran).
const queueKeys = (): string[] => read().flatMap((item) => keysOf(item));

// Kunci item yang masih di antrian / sedang diunduh / dijeda di Download Manager engine (kosong di luar aplikasi).
function nativeKeys(): Set<string> {
    try {
        const raw = (window as any).StremioNative?.dlKeys?.();
        const parsed = raw ? JSON.parse(raw) : [];
        return new Set<string>(Array.isArray(parsed) ? parsed.map((k: unknown) => String(k)) : []);
    } catch (_) {
        return new Set<string>();
    }
}

function nativeActiveCount(): number {
    try {
        const raw = (window as any).StremioNative?.dlList?.();
        const parsed = raw ? JSON.parse(raw) : [];
        return Array.isArray(parsed) ? parsed.filter((d: any) => d && (d.state === 'QUEUED' || d.state === 'DOWNLOADING' || d.state === 'PAUSED')).length : 0;
    } catch (_) {
        return 0;
    }
}

// Himpunan penanda untuk sorotan hijau pada daftar stream: ada di antrean UI ATAU sedang di Download Manager.
// Begitu tidak ada di antrean / unduhan selesai / dihapus / dibatalkan, sorotan hilang sendiri.
export const useSavedIds = (): Set<string> => {
    const compute = () => new Set<string>([...queueKeys(), ...nativeKeys()]);
    const [saved, setSaved] = useState<Set<string>>(compute);
    useEffect(() => {
        const update = () => setSaved((prev) => {
            const next = compute();
            if (prev.size === next.size && [...next].every((k) => prev.has(k))) return prev;
            return next;
        });
        update();
        window.addEventListener(EVENT, update);
        window.addEventListener('storage', update);
        const timer = window.setInterval(update, 1500);   // status Download Manager berubah di sisi native
        return () => {
            window.removeEventListener(EVENT, update);
            window.removeEventListener('storage', update);
            window.clearInterval(timer);
        };
    }, []);
    return saved;
};

// Ambil magnet dari sebuah stream addon (deep link atau dirakit dari infoHash).
export const magnetFromStream = (stream: any): string | null => {
    const fromLinks = stream?.deepLinks?.externalPlayer?.magnet;
    if (typeof fromLinks === 'string' && fromLinks.startsWith('magnet:')) return fromLinks;
    if (typeof stream?.infoHash === 'string' && stream.infoHash.length > 0) {
        const trackers = (Array.isArray(stream.sources) ? stream.sources : [])
            .filter((source: unknown) => typeof source === 'string' && source.startsWith('tracker:'))
            .map((source: string) => `&tr=${encodeURIComponent(source.slice(8))}`)
            .join('');
        const name = typeof stream.name === 'string' && stream.name.length > 0 ? `&dn=${encodeURIComponent(stream.name)}` : '';
        return `magnet:?xt=urn:btih:${stream.infoHash}${name}${trackers}`;
    }
    return null;
};

// Jembatan ke engine native: Download Manager mengambil item PALING ATAS dari daftar ini, lalu item itu dihapus
// (yang di bawahnya naik mengisi). Native mengintip lewat localStorage tiap kali engine punya slot kosong (maksimal 2 unduhan berjalan).
(window as any).__v3DlTake = (): string => {
    const items = read();
    if (items.length === 0) return '';
    const first = items[0];
    write(items.slice(1));
    return JSON.stringify(first);
};

// ---- Progres Download Manager (engine native), dibaca tiap detik selama halaman terbuka ----
export type NativeDownload = {
    id: string,
    name: string,
    state: 'QUEUED' | 'DOWNLOADING' | 'PAUSED' | 'COMPLETED' | 'CANCELED' | 'FAILED',
    label: string,
    total: number,
    downloaded: number,
    speed: number,
    eta: number,
    error: string,
};

const nativeBridge = () => (window as any).StremioNative;

export const useNativeDownloads = (): NativeDownload[] => {
    const [items, setItems] = useState<NativeDownload[]>([]);
    useEffect(() => {
        const bridge = nativeBridge();
        if (!bridge || typeof bridge.dlList !== 'function') return;
        const poll = () => {
            try {
                const next = JSON.parse(bridge.dlList() || '[]');
                setItems((prev) => JSON.stringify(prev) === JSON.stringify(next) ? prev : next);
            } catch (_) {
                // abaikan
            }
        };
        poll();
        const timer = window.setInterval(poll, 1000);
        return () => window.clearInterval(timer);
    }, []);
    return items;
};

export const nativeDownloadAction = (action: 'dlPause' | 'dlResume' | 'dlDelete', id: string) => {
    try { nativeBridge()?.[action]?.(id); } catch (_) { /* abaikan */ }
};
