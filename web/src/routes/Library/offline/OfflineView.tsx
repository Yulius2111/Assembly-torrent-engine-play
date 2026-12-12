import React, { useCallback, useEffect, useMemo, useState } from 'react';
import Icon from '@stremio/stremio-icons/react';
import SegmentedControl from 'stremio/components/SegmentedControl';
import MetaItemJs from 'stremio/components/MetaItem';
import useProfile from 'stremio/common/useProfile';
import libraryStyles from '../styles.less';
import { groupFiles } from './parse';
import type { Entry, ParsedFile } from './parse';
import {
    DEFAULT_CFG, PROGRESS_EVENT, cachedMeta, clearMetas, loadCachedFiles, lookupMeta, passesCfg, playFile, progressRatio,
    readCfg, readProgress, saveCachedFiles, saveCfg, syncAddonSignature,
} from './store';
import type { AddonRef, Cfg, Meta, Progress } from './store';
import styles from './Offline.less';

// Pustaka lokal: tab Movie / Series memakai komponen asli Stremio. Batas menit/MB (bekas tab Undefined) ada di panel kontrol (ikon gear).
const MetaItem = MetaItemJs as unknown as React.ComponentType<Record<string, unknown>>;
const native = () => (window as any).StremioNative;
const gb = (bytes: number) => (bytes >= 1e9 ? `${(bytes / 1e9).toFixed(2)} GB` : `${Math.round(bytes / 1e6)} MB`);
const pad = (n: number | null) => String(n ?? 0).padStart(2, '0');
const hm = (ms?: number) => {
    if (!ms || ms <= 0) return '';
    const min = Math.round(ms / 60000);
    return min >= 60 ? `${Math.floor(min / 60)}j ${min % 60}m` : `${min} mnt`;
};

type Folder = { path: string, builtin: boolean, exists: boolean };
const readFolders = (): Folder[] => {
    try { return JSON.parse(native()?.offlineFolders?.() || '[]') as Folder[]; } catch (_) { return []; }
};
const shortPath = (path: string) => path.replace(/^\/storage\/emulated\/0\/?/, '/').replace(/^\/storage\//, 'SD ');

const usePositions = () => {
    const [progress, setProgress] = useState<Record<string, Progress>>(readProgress);
    useEffect(() => {
        const update = () => setProgress(readProgress());
        window.addEventListener(PROGRESS_EVENT, update);
        return () => window.removeEventListener(PROGRESS_EVENT, update);
    }, []);
    return progress;
};

const Bar = ({ ratio }: { ratio: number }) => (
    ratio > 0 ? <div className={styles['progress']}><div className={styles['fill']} style={{ width: `${Math.round(ratio * 100)}%` }} /></div> : null
);

const FileRow = ({ file, title, label, progress }: { file: ParsedFile, title: string, label: string, progress: Progress | undefined }) => (
    <button className={styles['file']} onClick={() => playFile(file, title)}>
        <div className={styles['play']}>▶</div>
        <div>
            <div className={styles['file-name']}>{label}</div>
            <div className={styles['file-dir']}>{file.dir}</div>
            <div className={styles['file-meta']}>{[gb(file.size), hm(file.dur), progress?.at ? 'pernah diputar' : ''].filter(Boolean).join(' • ')}</div>
        </div>
        <Bar ratio={progressRatio(progress)} />
    </button>
);

const Detail = ({ entry, meta, progress, onClose }: { entry: Entry, meta: Meta | undefined, progress: Record<string, Progress>, onClose: () => void }) => {
    const name = meta && meta.id ? meta.name : entry.title;
    const poster = meta && meta.id ? meta.poster : null;
    const seasons = useMemo(() => Array.from(new Set(entry.files.map((f) => f.season ?? 0))).sort((a, b) => a - b), [entry]);
    const lastSeason = useMemo(() => {
        const watched = entry.files.filter((f) => progress[f.path]?.at).sort((a, b) => (progress[b.path]?.at ?? 0) - (progress[a.path]?.at ?? 0))[0];
        return watched?.season ?? seasons[0];
    }, [entry, progress, seasons]);
    const [season, setSeason] = useState<number>(lastSeason ?? 0);
    const files = entry.kind === 'series' ? entry.files.filter((f) => (f.season ?? 0) === season) : entry.files;

    return (
        <div className={styles['detail']}>
            <button className={styles['back']} onClick={onClose}>← Kembali</button>
            <div className={styles['head']}>
                {poster ? <img className={styles['cover']} src={poster} alt={''} /> : null}
                <div>
                    <div className={styles['title']}>{name}</div>
                    <div className={styles['meta']}>
                        {[entry.year ?? (meta && meta.id ? meta.year : null), entry.kind === 'series' ? `${entry.files.length} episode` : null].filter(Boolean).join(' • ')}
                    </div>
                </div>
            </div>
            {
                entry.kind === 'series' ?
                    <div className={styles['seasons']}>
                        {seasons.map((n) => (
                            <button key={n} className={`${styles['chip']} ${n === season ? styles['on'] : ''}`} onClick={() => setSeason(n)}>
                                {n === 0 ? 'Lainnya' : `Season ${n}`}
                            </button>
                        ))}
                    </div>
                    :
                    null
            }
            {files.map((file) => (
                <FileRow
                    key={file.path}
                    file={file}
                    title={entry.kind === 'series' ? `${name} S${pad(file.season)}E${pad(file.episode)}` : name}
                    label={entry.kind === 'series' ? `E${pad(file.episode)} · ${file.name}` : file.name}
                    progress={progress[file.path]}
                />
            ))}
        </div>
    );
};

type StepperProps = { label: string, value: number, step: number, unit: string, onChange: (value: number) => void };
const Stepper = ({ label, value, step, unit, onChange }: StepperProps) => (
    <div className={styles['row']}>
        <div className={styles['label']}>{label}</div>
        <div className={styles['stepper']}>
            <button aria-label={'Kurangi'} onClick={() => onChange(Math.max(0, value - step))}>−</button>
            <input
                type={'number'}
                inputMode={'numeric'}
                min={0}
                value={value}
                aria-label={`${label} (${unit})`}
                onChange={(e) => onChange(Math.max(0, Math.floor(Number(e.target.value) || 0)))}
            />
            <button aria-label={'Tambah'} onClick={() => onChange(value + step)}>+</button>
        </div>
    </div>
);

type PanelProps = {
    cfg: Cfg,
    total: number,
    hidden: number,
    access: boolean,
    scanning: boolean,
    folders: Folder[],
    onCfg: (cfg: Cfg) => void,
    onScan: () => void,
    onAccess: () => void,
    onRefreshCovers: () => void,
    onAddFolder: () => void,
    onRemoveFolder: (path: string) => void,
};
const ControlPanel = ({ cfg, total, hidden, access, scanning, folders, onCfg, onScan, onAccess, onRefreshCovers, onAddFolder, onRemoveFolder }: PanelProps) => (
    <div className={styles['panel']}>
        <div className={styles['panel-title']}>Kontrol pustaka</div>
        <div className={styles['panel-hint']}>
            Video di bawah batas ini tidak ditampilkan di tab Movie maupun Series. Add-on (cover &amp; info) mengikuti add-on yang terpasang di aplikasi Stremio ini.
        </div>
        <Stepper label={'Durasi minimum'} unit={'menit'} step={5} value={cfg.minMin} onChange={(minMin) => onCfg({ ...cfg, minMin })} />
        <Stepper label={'Ukuran minimum'} unit={'MB'} step={50} value={cfg.minMb} onChange={(minMb) => onCfg({ ...cfg, minMb })} />
        <div className={styles['summary']}>
            {total - hidden} video tampil, {hidden} disembunyikan dari {total} file.
            <br />
            File di bawah 20 MB tidak pernah dipindai. Durasi yang tidak terbaca hanya dinilai dari ukuran.
        </div>
        <div className={styles['panel-title']}>Folder yang dipindai</div>
        <div className={styles['panel-hint']}>
            Folder film &amp; unduhan umum dipindai otomatis ({folders.filter((f) => f.builtin).length} folder ditemukan di HP ini). Tambahkan folder lain dengan tombol Add.
        </div>
        {folders.filter((f) => !f.builtin).map((f) => (
            <div key={f.path} className={styles['folder']}>
                <div className={styles['folder-path']}>{shortPath(f.path)}{f.exists ? '' : ' (tidak ada)'}</div>
                <button className={styles['button']} onClick={() => onRemoveFolder(f.path)}>Hapus</button>
            </div>
        ))}
        <details className={styles['folder-default']}>
            <summary>Lihat folder default</summary>
            {folders.filter((f) => f.builtin).map((f) => <div key={f.path} className={styles['folder-path']}>{shortPath(f.path)}</div>)}
        </details>
        <div className={styles['actions']}>
            <button className={styles['button']} onClick={onAddFolder}>+ Add folder</button>
        </div>
        <div className={styles['actions']}>
            {access ?
                <button className={`${styles['button']} ${styles['primary']}`} disabled={scanning} onClick={onScan}>{scanning ? 'Memindai…' : 'Pindai ulang'}</button>
                :
                <button className={`${styles['button']} ${styles['primary']}`} onClick={onAccess}>Beri akses semua file</button>
            }
            <button className={styles['button']} onClick={onRefreshCovers}>Muat ulang cover</button>
            <button className={styles['button']} onClick={() => onCfg(DEFAULT_CFG)}>Reset batas</button>
        </div>
    </div>
);

const OfflineView = () => {
    const profile = useProfile();
    const addons = useMemo<AddonRef[]>(
        () => (profile.addons || []).map((a: any) => ({ transportUrl: a.transportUrl, manifest: a.manifest })),
        [profile.addons]
    );
    const [files, setFiles] = useState<any[]>(loadCachedFiles);
    const [access, setAccess] = useState<boolean>(() => { try { return !!native()?.offlineAccess(); } catch (_) { return false; } });
    const [scanning, setScanning] = useState(false);
    const [error, setError] = useState('');
    const [folders, setFolders] = useState<Folder[]>(readFolders);
    const [metas, setMetas] = useState<Record<string, Meta | undefined>>({});
    const [metaRound, setMetaRound] = useState(0);
    const [openKey, setOpenKey] = useState<string | null>(null);
    const [view, setView] = useState<'movie' | 'series'>('movie');
    const [panel, setPanel] = useState(false);
    const [cfg, setCfg] = useState<Cfg>(readCfg);
    const progress = usePositions();

    const changeCfg = useCallback((next: Cfg) => { setCfg(next); saveCfg(next); }, []);

    const scan = useCallback(() => {
        if (!native()?.offlineScan) return;
        setScanning(true);
        setError('');
        try { native().offlineScan(); } catch (e: any) { setScanning(false); setError(String(e?.message || e)); }
    }, []);

    useEffect(() => {
        const onScan = ({ detail }: any) => {
            setScanning(false);
            if (detail?.error) setError(detail.error);
            if (Array.isArray(detail?.files)) {
                setFiles(detail.files);
                saveCachedFiles(detail.files);
            }
        };
        window.addEventListener('offlinescan', onScan);
        return () => window.removeEventListener('offlinescan', onScan);
    }, []);

    // Izin akses file diminta di sini (bukan saat app dibuka): saat tab Offline pertama kali dimasuki, atau tiap masuk tab selama izin belum ada.
    useEffect(() => {
        let granted = false;
        try { granted = !!native()?.offlineAccess(); } catch (_) { granted = false; }
        if (!granted) {
            try { native()?.offlineRequest(); } catch (_) { /* tombol manual tetap tersedia */ }
        }
    }, []);

    // Hasil tombol Add: folder baru tersimpan di native, lalu daftar dimuat ulang dan dipindai.
    useEffect(() => {
        const onFolders = ({ detail }: any) => {
            setFolders(readFolders());
            if (detail?.error) setError(detail.error);
            if (detail?.added) scan();
        };
        window.addEventListener('offlinefolders', onFolders);
        return () => window.removeEventListener('offlinefolders', onFolders);
    }, [scan]);

    // Tiap tab dibuka: pindai inkremental (hanya file baru yang dihitung ulang di sisi native; daftar lama langsung tampil dari cache).
    useEffect(() => {
        if (access) scan();
    }, [access, scan]);

    useEffect(() => {
        // Setelah pengguna memberi izin di layar Pengaturan dan kembali ke app.
        const recheck = () => {
            try { setAccess(!!native()?.offlineAccess()); } catch (_) { setAccess(false); }
        };
        window.addEventListener('focus', recheck);
        document.addEventListener('visibilitychange', recheck);
        return () => {
            window.removeEventListener('focus', recheck);
            document.removeEventListener('visibilitychange', recheck);
        };
    }, []);

    const visible = useMemo(() => files.filter((f) => passesCfg(f, cfg)), [files, cfg]);
    const entries = useMemo(() => {
        const list = groupFiles(visible);
        const last = (entry: Entry) => Math.max(0, ...entry.files.map((f) => progress[f.path]?.at ?? 0));
        return list.sort((a, b) => (last(b) - last(a)) || a.title.localeCompare(b.title));
    }, [visible, progress]);
    const movies = useMemo(() => entries.filter((e) => e.kind === 'movie'), [entries]);
    const series = useMemo(() => entries.filter((e) => e.kind === 'series'), [entries]);
    const list = view === 'movie' ? movies : series;

    // Cover & info: dicari sekali lewat add-on terpasang lalu disimpan; judul yang sudah ada tidak dicari ulang.
    useEffect(() => {
        syncAddonSignature(addons);
    }, [addons]);

    useEffect(() => {
        let cancelled = false;
        const queue = entries.filter((entry) => !metas[entry.key]);
        const next = async () => {
            while (!cancelled) {
                const entry = queue.shift();
                if (!entry) return;
                const known = cachedMeta(entry.key);
                const meta = known && (known.id !== null || Date.now() - known.at < 3 * 24 * 3600 * 1000) ? known : await lookupMeta(entry, addons);
                if (!cancelled) setMetas((current) => ({ ...current, [entry.key]: meta }));
            }
        };
        const workers = [next(), next(), next()];
        return () => { cancelled = true; void workers; };
    }, [entries, addons, metaRound]);

    const refreshCovers = useCallback(() => {
        clearMetas();
        setMetas({});
        setMetaRound((n) => n + 1);
    }, []);

    const opened = openKey ? entries.find((entry) => entry.key === openKey) ?? null : null;
    useEffect(() => {
        if (!opened && !panel) return;
        const close = () => {
            (window as any).__extClose = null;
            if (opened) setOpenKey(null); else setPanel(false);
        };
        (window as any).__extClose = close;
        return () => { if ((window as any).__extClose === close) (window as any).__extClose = null; };
    }, [opened, panel]);

    if (!native()) {
        return <div className={styles['notice']}>Pustaka lokal hanya tersedia di aplikasi Android.</div>;
    }

    const requestAccess = () => { try { native().offlineRequest(); } catch (_) { setError('Gagal membuka pengaturan izin'); } };
    const addFolder = () => {
        setError('');
        if (!access) { requestAccess(); return; }
        try { native().offlineAddFolder(); } catch (_) { setError('Gagal membuka pemilih folder'); }
    };
    const removeFolder = (path: string) => {
        try { native().offlineRemoveFolder(path); } catch (_) { return; }
        setFolders(readFolders());
        scan();
    };

    return (
        <div className={styles['offline']}>
            <div className={styles['top']}>
                <SegmentedControl
                    className={styles['tabs']}
                    options={[
                        { value: 'movie', label: 'Movie', count: movies.length },
                        { value: 'series', label: 'Series', count: series.length },
                    ]}
                    value={view}
                    ariaLabel={'Pustaka lokal'}
                    stretch={true}
                    onSelect={(value: string) => { setView(value === 'series' ? 'series' : 'movie'); setPanel(false); }}
                />
                <button className={styles['add']} aria-label={'Tambah folder'} onClick={addFolder}>+ Add</button>
                <button className={`${styles['gear']} ${panel ? styles['on'] : ''}`} aria-label={'Kontrol pustaka'} onClick={() => setPanel((p) => !p)}>
                    <Icon className={styles['icon']} name={'settings'} />
                </button>
            </div>
            {scanning || error ? <div className={styles['status']}>{scanning ? 'Memindai penyimpanan…' : ''}{error ? ` ${error}` : ''}</div> : null}
            {
                panel ?
                    <ControlPanel
                        cfg={cfg}
                        total={files.length}
                        hidden={files.length - visible.length}
                        access={access}
                        scanning={scanning}
                        folders={folders}
                        onCfg={changeCfg}
                        onScan={scan}
                        onAccess={requestAccess}
                        onRefreshCovers={refreshCovers}
                        onAddFolder={addFolder}
                        onRemoveFolder={removeFolder}
                    />
                    :
                    !access ?
                        <div className={styles['notice']}>
                            Untuk menampilkan video yang ada di HP, app perlu akses ke semua file.
                            <br /><br />
                            <button className={`${styles['button']} ${styles['primary']}`} onClick={requestAccess}>Beri akses semua file</button>
                        </div>
                        :
                        list.length === 0 && !scanning ?
                            <div className={styles['notice']}>
                                {files.length > 0 && visible.length === 0 ?
                                    'Semua video tersembunyi oleh batas menit/ukuran. Ubah di ikon gear.'
                                    :
                                    view === 'movie' ? 'Tidak ada film ditemukan.' : 'Tidak ada serial ditemukan.'}
                            </div>
                            :
                            <div className={`${libraryStyles['meta-items-container']} animation-fade-in`}>
                                {list.map((entry) => {
                                    const meta = metas[entry.key];
                                    const name = meta && meta.id ? meta.name : entry.title;
                                    const poster = meta && meta.id ? meta.poster : null;
                                    const latest = entry.files
                                        .filter((f) => progress[f.path]?.at)
                                        .sort((a, b) => (progress[b.path]?.at ?? 0) - (progress[a.path]?.at ?? 0))[0];
                                    return (
                                        <MetaItem
                                            key={entry.key}
                                            type={entry.kind}
                                            name={name}
                                            poster={poster || undefined}
                                            posterShape={'poster'}
                                            progress={latest ? Math.round(progressRatio(progress[latest.path]) * 100) : 0}
                                            onClick={() => setOpenKey(entry.key)}
                                        />
                                    );
                                })}
                            </div>
            }
            {opened ? <Detail entry={opened} meta={metas[opened.key]} progress={progress} onClose={() => setOpenKey(null)} /> : null}
        </div>
    );
};

export default OfflineView;
