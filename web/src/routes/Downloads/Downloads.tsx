import React, { useCallback, useEffect, useMemo, useState } from 'react';
import classNames from 'classnames';
import { MainNavBars } from 'stremio/components';
import { nativeDownloadAction, removeUnduhanMany, useNativeDownloads, useUnduhan } from 'stremio/common/unduhan';
import type { NativeDownload } from 'stremio/common/unduhan';
import UnduhanList from '../Library/UnduhanList';
import useLongPress from './useLongPress';
import styles from './Downloads.less';

const mb = (b: number) => (b / 1048576).toFixed(1);
const rate = (b: number) => b >= 1048576 ? (b / 1048576).toFixed(1) + ' MB/s' : Math.round(b / 1024) + ' KB/s';
const eta = (s: number) => s < 0 ? '--' : s < 60 ? s + 's' : s < 3600 ? Math.floor(s / 60) + 'm ' + (s % 60) + 's' : Math.floor(s / 3600) + 'h ' + Math.floor((s % 3600) / 60) + 'm';
const COLORS: { [key: string]: string } = { QUEUED: '#8e9bae', DOWNLOADING: '#22b8d8', PAUSED: '#e0a33a', COMPLETED: '#54b88f', CANCELED: '#e0a33a', FAILED: '#e88f8f' };

type CardProps = {
    d: NativeDownload,
    selecting: boolean,
    checked: boolean,
    onToggle: (key: string) => void,
    onStartSelect: (key: string) => void,
};

const Card = ({ d, selecting, checked, onToggle, onStartSelect }: CardProps) => {
    const [armed, setArmed] = useState(false);
    const key = 'n:' + d.id;
    const { handlers, consumeClick } = useLongPress(() => { if (!selecting) onStartSelect(key); });

    useEffect(() => {
        if (!armed) return;
        const timer = window.setTimeout(() => setArmed(false), 3000);
        return () => window.clearTimeout(timer);
    }, [armed]);

    const percent = d.total > 0 ? Math.min(100, Math.floor((d.downloaded * 100) / d.total)) : 0;
    const live = d.state === 'DOWNLOADING';
    const color = COLORS[d.state] || '#8e9bae';
    const canToggle = d.state === 'QUEUED' || d.state === 'DOWNLOADING' || d.state === 'PAUSED' || d.state === 'FAILED';
    const toggle = () => nativeDownloadAction(d.state === 'PAUSED' || d.state === 'FAILED' ? 'dlResume' : 'dlPause', d.id);
    const remove = () => {
        if (armed) { setArmed(false); nativeDownloadAction('dlDelete', d.id); } else setArmed(true);
    };
    const onClick = () => {
        if (consumeClick()) return;
        if (selecting) onToggle(key);
    };

    return (
        <div {...handlers} className={classNames(styles['card'], { [styles['selecting']]: selecting, [styles['checked']]: checked })} onClick={onClick}>
            <div className={styles['card-head']}>
                {selecting ? <div className={styles['check']} role={'checkbox'} aria-checked={checked}>{checked ? '✓' : ''}</div> : null}
                <div className={styles['card-name']}>{d.name}</div>
                <span className={styles['badge']} style={{ background: color }}>{d.label}</span>
            </div>
            <div className={styles['bar']}><div className={styles['bar-fill']} style={{ width: percent + '%', background: color }} /></div>
            <div className={styles['row']}><span>{mb(d.downloaded)} / {mb(d.total)} MB</span><b>{percent}%</b></div>
            <div className={styles['row-muted']}><span>{live ? rate(d.speed) : '-'}</span><span>ETA {live ? eta(d.eta) : '--'}</span></div>
            {d.state === 'FAILED' && d.error ? <div className={styles['error']}>{d.error}</div> : null}
            {
                selecting ?
                    null
                    :
                    <div className={styles['actions']}>
                        <button className={styles['btn']} style={{ color: '#22b8d8' }} disabled={!canToggle} onClick={toggle}>
                            {d.state === 'PAUSED' || d.state === 'FAILED' ? 'Play' : 'Pause'}
                        </button>
                        <button className={styles['btn']} style={{ color: '#e88f8f' }} onClick={remove}>
                            {armed ? 'Hapus file?' : 'Delete'}
                        </button>
                    </div>
            }
        </div>
    );
};

// Halaman Unduhan (tab bawah): progres Download Manager di paling atas, lalu antrean magnet.
// Tekan lama sebuah item = mode multi-pilih; di paling atas muncul dua tombol: Pilih semua dan Hapus (yang dipilih).
const Downloads = () => {
    const downloads = useNativeDownloads();
    const queued = useUnduhan();
    const isNative = !!(window as any).StremioNative;
    const empty = downloads.length === 0 && queued.length === 0;

    const [selecting, setSelecting] = useState(false);
    const [selected, setSelected] = useState<Set<string>>(() => new Set());
    const [armed, setArmed] = useState(false);

    const allKeys = useMemo(() => [...downloads.map((d) => 'n:' + d.id), ...queued.map((item) => 'q:' + item.id)], [downloads, queued]);

    // Item yang hilang sendiri (selesai / dihapus) dibuang dari pilihan; tanpa pilihan tersisa = keluar dari mode pilih.
    useEffect(() => {
        const alive = new Set(allKeys);
        setSelected((prev) => {
            const next = new Set([...prev].filter((key) => alive.has(key)));
            return next.size === prev.size ? prev : next;
        });
    }, [allKeys]);

    useEffect(() => {
        if (selecting && selected.size === 0) setSelecting(false);
    }, [selecting, selected]);

    useEffect(() => {
        if (!armed) return;
        const timer = window.setTimeout(() => setArmed(false), 3000);
        return () => window.clearTimeout(timer);
    }, [armed]);

    const onStartSelect = useCallback((key: string) => {
        setSelecting(true);
        setSelected(new Set([key]));
        setArmed(false);
    }, []);

    const onToggle = useCallback((key: string) => {
        setArmed(false);
        setSelected((prev) => {
            const next = new Set(prev);
            if (next.has(key)) next.delete(key); else next.add(key);
            return next;
        });
    }, []);

    const allSelected = allKeys.length > 0 && selected.size === allKeys.length;
    const onSelectAll = () => {
        setArmed(false);
        setSelected(allSelected ? new Set() : new Set(allKeys));
    };

    const onDeleteSelected = () => {
        if (!armed) { setArmed(true); return; }
        const nativeIds = [...selected].filter((key) => key.startsWith('n:')).map((key) => key.slice(2));
        const queueIds = [...selected].filter((key) => key.startsWith('q:')).map((key) => key.slice(2));
        nativeIds.forEach((id) => nativeDownloadAction('dlDelete', id));
        if (queueIds.length) removeUnduhanMany(queueIds);
        setArmed(false);
        setSelected(new Set());
        setSelecting(false);
    };

    return (
        <MainNavBars className={styles['downloads']} route={'downloads'}>
            <div className={styles['downloads-content']}>
                {
                    selecting ?
                        <div className={styles['select-bar']}>
                            <button className={styles['select-btn']} onClick={onSelectAll}>{allSelected ? 'Batal pilih' : 'Pilih semua'}</button>
                            <button className={classNames(styles['select-btn'], styles['danger'])} disabled={selected.size === 0} onClick={onDeleteSelected}>
                                {armed ? `Yakin hapus ${selected.size}?` : `Hapus (${selected.size})`}
                            </button>
                        </div>
                        :
                        null
                }
                {downloads.length ? <div className={styles['section-title']}>Sedang diunduh</div> : null}
                {downloads.map((d) => <Card key={d.id} d={d} selecting={selecting} checked={selected.has('n:' + d.id)} onToggle={onToggle} onStartSelect={onStartSelect} />)}
                {queued.length ? <div className={styles['section-title']}>Antrean</div> : null}
                <UnduhanList quiet={true} selecting={selecting} selected={selected} onToggle={onToggle} onStartSelect={onStartSelect} />
                {empty ?
                    <div className={styles['empty']}>
                        {isNative ? 'Belum ada unduhan. Tekan tombol Download di halaman film atau serial, atau geser sebuah stream ke kanan.' : 'Unduhan hanya tersedia di aplikasi.'}
                    </div>
                    : null}
            </div>
        </MainNavBars>
    );
};

export default Downloads;
