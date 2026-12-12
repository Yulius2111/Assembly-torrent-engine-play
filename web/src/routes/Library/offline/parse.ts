// Pustaka lokal: membaca nama file/folder video lalu mengelompokkannya per film / serial.
// Parser ini dipindah dari proyek LibraryVideo (lebih tahan banting: tag grup, nama situs, S01E02, 1x02, "Season 1 Episode 2", folder Season N).

export type OfflineFile = { path: string, name: string, size: number, mtime: number, dur?: number };
export type ParsedFile = OfflineFile & { season: number | null, episode: number | null, dir: string };
export type Entry = {
    key: string,
    kind: 'movie' | 'series',
    title: string,
    year: string | null,
    files: ParsedFile[],
};

const JUNK = /^(480p|540p|576p|720p|1080[pi]|1440p|2160p|4k|uhd|fhd|bluray|blu-ray|brrip|bdrip|bdremux|remux|web-?dl|web-?rip|web|hdrip|dvdrip|dvdscr|hdtv|hdcam|camrip|cam|hdts|telesync|x264|x265|h264|h265|hevc|avc|av1|xvid|divx|10bit|8bit|hdr|hdr10|dv|aac|aac2|ac3|eac3|dd5|ddp5|dd|ddp|dts|truehd|atmos|flac|mp3|5\.1|7\.1|nf|amzn|dsnp|hmax|repack|proper|extended|uncut|unrated|remastered|imax|multi|dual|dubbed|subbed|softsub|hardsub|subindo|indosub|sub|yify|yts|rarbg|pahe|psa)$/i;
const VIDEO_EXT = /\.(mkv|mp4|avi|mov|wmv|flv|webm|m4v|ts|m2ts|mpe?g|3gp|vob|ogv|rmvb)$/i;
const SEASON_DIR = /^(season|musim|s)\s*\d+$/i;

const dirOf = (path: string): string => path.slice(0, Math.max(path.lastIndexOf('/'), 0));

type Parsed = { title: string, year: string | null, season: number | null, ep: number | null };

const parsePath = (path: string): Parsed => {
    const parts = path.split('/');
    const file = parts.pop() as string;
    const s = file.replace(VIDEO_EXT, '')
        .replace(/^\s*(\[[^\]]*\]|\([^)]*\))\s*/, '')
        .replace(/^(www\.)?[\w-]+\.(com|net|org|id|me|to|cc|xyz)\s*[-_ ]+/i, '')
        .replace(/_/g, ' ')
        .replace(/\.(?!\d\b)|(?<!\b\d)\./g, ' ')
        .replace(/['’]/g, '');

    let season: number | null = null;
    let ep: number | null = null;
    let cut = s.length;
    const pats: RegExp[] = [
        /\bS(\d{1,2})\s*[ .-]?\s*E(\d{1,4})/i,
        /\b(\d{1,2})x(\d{2,3})\b/,
        /\bSeason\s*(\d{1,2}).*?\bEp(?:isode|s)?\s*(\d{1,4})/i,
        /\b(?:Episode|Eps?|E)\s*(\d{1,4})\b/i,
        /\s-\s(\d{1,4})(?:v\d)?(?=\s*$|\s*[[(])/,
    ];
    for (let i = 0; i < pats.length; i++) {
        const m = s.match(pats[i]);
        if (m) {
            season = i < 3 ? +m[1] : 1;
            ep = +(i < 3 ? m[2] : m[1]);
            cut = m.index ?? s.length;
            break;
        }
    }
    const folderS = parts.join('/').match(/(?:Season|Musim|\bS)\s*(\d{1,2})(?!\d)/i);
    if (folderS) {
        const lead = s.match(/^\s*(\d{1,3})\b/);
        if (ep === null && lead) {
            ep = +lead[1];
            season = +folderS[1];
            cut = 0;
        } else if (ep !== null && season === 1) {
            season = +folderS[1];
        }
    }

    let head = s.slice(0, cut);
    let year: string | null = null;
    const years = [...head.matchAll(/\b(19\d\d|20\d\d)\b/g)].filter((y) => (y.index ?? 0) > 0);
    if (years.length) {
        const y = years[years.length - 1];
        year = y[1];
        head = head.slice(0, y.index);
    }
    const words = head.replace(/[[({][^\])}]*[\])}]?/g, ' ').split(/\s+/).filter(Boolean);
    const j = words.findIndex((w, i) => i > 0 && (JUNK.test(w.split('-')[0]) || JUNK.test(w)));
    let title = (j > 0 ? words.slice(0, j) : words).join(' ').replace(/[\s\-–:]+$/, '').trim();
    if (!title || (/^\d{1,3}$/.test(title) && ep !== null)) {
        const folder = parts.reverse().find((p) => p && !SEASON_DIR.test(p) && !/^(movies?|videos?|download|downloads|film|films|series|tv|dcim|sdcard|storage|emulated|0)$/i.test(p));
        if (folder) title = parsePath(folder).title;
    }
    return { title: title || file.replace(VIDEO_EXT, ''), year, season, ep };
};

export const normalize = (text: string): string => text.toLowerCase().replace(/['’]/g, '').replace(/[^\p{L}\p{N}]+/gu, '');

export const parseFile = (file: OfflineFile): { file: ParsedFile, title: string, year: string | null, kind: 'movie' | 'series' } => {
    const p = parsePath(file.path);
    const isSeries = p.ep !== null;
    return {
        file: { ...file, season: isSeries ? (p.season ?? 1) : null, episode: p.ep, dir: dirOf(file.path) },
        title: p.title,
        year: p.year,
        kind: isSeries ? 'series' : 'movie',
    };
};

export const groupFiles = (files: OfflineFile[]): Entry[] => {
    const map = new Map<string, Entry>();
    for (const file of files) {
        const parsed = parseFile(file);
        const key = (parsed.kind === 'series' ? 'tv:' : 'mv:') + normalize(parsed.title) + (parsed.kind === 'movie' ? (parsed.year ?? '') : '');
        const existing = map.get(key);
        if (existing) {
            existing.files.push(parsed.file);
            if (!existing.year && parsed.year) existing.year = parsed.year;
        } else {
            map.set(key, { key, kind: parsed.kind, title: parsed.title, year: parsed.year, files: [parsed.file] });
        }
    }
    const entries = Array.from(map.values());
    for (const entry of entries) {
        entry.files.sort((a, b) => ((a.season ?? 0) - (b.season ?? 0)) || ((a.episode ?? 0) - (b.episode ?? 0)) || a.name.localeCompare(b.name));
    }
    return entries;
};
