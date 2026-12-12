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
const SAVED_KEY = 'v3UnduhanSaved';   // jejak permanen (tidak ikut terhapus saat item diambil Download Manager)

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

const readSaved = (): string[] => {
    try {
        const parsed = JSON.parse(localStorage.getItem(SAVED_KEY) || '[]');
        return Array.isArray(parsed) ? parsed : [];
    } catch (_) {
        return [];
    }
};

const markSaved = (keys: string[]) => {
    try {
        const merged = Array.from(new Set([...keys, ...readSaved()])).slice(0, 1500);
        localStorage.setItem(SAVED_KEY, JSON.stringify(merged));
    } catch (_) {
        // abaikan
    }
};

export const magnetHash = (magnet: string): string => {
    const match = /xt=urn:btih:([^&]+)/i.exec(magnet);
    return match ? match[1].toLowerCase() : magnet;
};

// Item baru selalu di paling atas; magnet yang sama dipindah ke atas, tidak dobel.
export const addUnduhan = (item: Omit<UnduhanItem, 'id' | 'addedAt'>) => {
    // Satu torrent bisa berisi banyak episode: id = hash + indeks file supaya tidak saling menimpa.
    const id = magnetHash(item.magnet) + (item.fileIdx !== undefined && item.fileIdx !== null ? ':' + item.fileIdx : '');
    const items = read().filter((existing) => existing.id !== id);
    items.unshift({ ...item, id, addedAt: Date.now() });
    // Catat permanen: hash torrent, id (hash+file) dan nama baris Ext, supaya sorotan hijau tetap ada setelah item diproses.
    markSaved([magnetHash(item.magnet), id, 'n:' + String(item.description || '').split('\n')[0]]);
    write(items);
};

export const removeUnduhan = (id: string) => {
    write(read().filter((item) => item.id !== id));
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

// Himpunan penanda "sudah masuk Unduhan" (permanen); dipakai untuk sorotan hijau pada daftar stream.
export const useSavedIds = (): Set<string> => {
    const [saved, setSaved] = useState<Set<string>>(() => new Set(readSaved()));
    useEffect(() => {
        const update = () => setSaved(new Set(readSaved()));
        window.addEventListener(EVENT, update);
        window.addEventListener('storage', update);
        return () => {
            window.removeEventListener(EVENT, update);
            window.removeEventListener('storage', update);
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

// Jembatan ke engine native: Download Manager mengambil item PALING BAWAH (tertua) dari daftar ini, lalu item itu dihapus.
// Native memanggil __v3DlTake() tiap kali engine punya slot kosong (maksimal 2 unduhan berjalan).
(window as any).__v3DlTake = (): string => {
    const items = read();
    if (items.length === 0) return '';
    const last = items[items.length - 1];
    write(items.slice(0, -1));
    return JSON.stringify(last);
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
