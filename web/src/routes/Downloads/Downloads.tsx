import React, { useEffect, useState } from 'react';
import { MainNavBars } from 'stremio/components';
import { nativeDownloadAction, useNativeDownloads, useUnduhan } from 'stremio/common/unduhan';
import type { NativeDownload } from 'stremio/common/unduhan';
import UnduhanList from '../Library/UnduhanList';
import styles from './Downloads.less';

const mb = (b: number) => (b / 1048576).toFixed(1);
const rate = (b: number) => b >= 1048576 ? (b / 1048576).toFixed(1) + ' MB/s' : Math.round(b / 1024) + ' KB/s';
const eta = (s: number) => s < 0 ? '--' : s < 60 ? s + 's' : s < 3600 ? Math.floor(s / 60) + 'm ' + (s % 60) + 's' : Math.floor(s / 3600) + 'h ' + Math.floor((s % 3600) / 60) + 'm';
const COLORS: { [key: string]: string } = { QUEUED: '#8e9bae', DOWNLOADING: '#22b8d8', PAUSED: '#e0a33a', COMPLETED: '#54b88f', CANCELED: '#e0a33a', FAILED: '#e88f8f' };

const Card = ({ d }: { d: NativeDownload }) => {
    const [armed, setArmed] = useState(false);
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

    return (
        <div className={styles['card']}>
            <div className={styles['card-head']}>
                <div className={styles['card-name']}>{d.name}</div>
                <span className={styles['badge']} style={{ background: color }}>{d.label}</span>
            </div>
            <div className={styles['bar']}><div className={styles['bar-fill']} style={{ width: percent + '%', background: color }} /></div>
            <div className={styles['row']}><span>{mb(d.downloaded)} / {mb(d.total)} MB</span><b>{percent}%</b></div>
            <div className={styles['row-muted']}><span>{live ? rate(d.speed) : '-'}</span><span>ETA {live ? eta(d.eta) : '--'}</span></div>
            {d.state === 'FAILED' && d.error ? <div className={styles['error']}>{d.error}</div> : null}
            <div className={styles['actions']}>
                <button className={styles['btn']} style={{ color: '#22b8d8' }} disabled={!canToggle} onClick={toggle}>
                    {d.state === 'PAUSED' || d.state === 'FAILED' ? 'Play' : 'Pause'}
                </button>
                <button className={styles['btn']} style={{ color: '#e88f8f' }} onClick={remove}>
                    {armed ? 'Hapus file?' : 'Delete'}
                </button>
            </div>
        </div>
    );
};

// Halaman Unduhan (dibuka dari logo unduhan): progres Download Manager di paling atas, lalu antrean magnet.
const Downloads = () => {
    const downloads = useNativeDownloads();
    const queued = useUnduhan();
    const isNative = !!(window as any).StremioNative;
    const empty = downloads.length === 0 && queued.length === 0;

    return (
        <MainNavBars className={styles['downloads']} route={'downloads'}>
            <div className={styles['downloads-content']}>
                {downloads.length ? <div className={styles['section-title']}>Sedang diunduh</div> : null}
                {downloads.map((d) => <Card key={d.id} d={d} />)}
                {queued.length ? <div className={styles['section-title']}>Antrean</div> : null}
                <UnduhanList quiet={true} />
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
