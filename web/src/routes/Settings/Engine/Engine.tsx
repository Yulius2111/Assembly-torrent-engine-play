import React, { useCallback, useEffect, useState } from 'react';
import { Toggle } from 'stremio/components';
import { Group, Row, RowButton } from '../components';

const native = () => (window as any).StremioNative;
const open = (screen: string) => () => { try { native().openEngine(screen); } catch (_) { /* di luar app Android */ } };

type DlSettings = {
    dir?: string,
    defaultDir?: string,
    custom?: boolean,
    background?: boolean,
    batteryIgnored?: boolean,
    batterySupported?: boolean,
};

const readSettings = (): DlSettings => {
    try { return JSON.parse(native()?.dlSettings?.() || '{}') as DlSettings; } catch (_) { return {}; }
};

const shortPath = (path?: string) => (path || '').replace('/storage/emulated/0', 'Internal').replace(/^\/storage\//, 'SD ');

// Pengaturan Download Manager: folder tujuan unduhan, jalan di latar belakang, dan pemeriksaan optimasi baterai.
const DownloadSettings = () => {
    const [settings, setSettings] = useState<DlSettings>(readSettings);
    const [message, setMessage] = useState('');
    const refresh = useCallback(() => setSettings(readSettings()), []);

    useEffect(() => {
        const onFolder = ({ detail }: any) => {
            refresh();
            if (detail?.error) setMessage(detail.error);
            else if (detail?.path) setMessage('Folder unduhan: ' + shortPath(detail.path));
        };
        window.addEventListener('dlfolder', onFolder);
        // Kembali dari layar pengaturan baterai: periksa ulang statusnya.
        window.addEventListener('focus', refresh);
        document.addEventListener('visibilitychange', refresh);
        return () => {
            window.removeEventListener('dlfolder', onFolder);
            window.removeEventListener('focus', refresh);
            document.removeEventListener('visibilitychange', refresh);
        };
    }, [refresh]);

    const pickFolder = () => { try { native().dlPickFolder(); } catch (_) { setMessage('Hanya tersedia di aplikasi.'); } };
    const resetFolder = () => {
        try { native().dlResetFolder(); } catch (_) { return; }
        setMessage('Kembali ke folder bawaan.');
        refresh();
    };
    const toggleBackground = () => {
        try { native().dlSetBackground(!settings.background); } catch (_) { return; }
        refresh();
    };
    const checkBattery = () => { try { native().dlBatteryRequest(); } catch (_) { setMessage('Hanya tersedia di aplikasi.'); } };

    const batteryText = settings.batterySupported === false ?
        'Tidak perlu di versi Android ini.'
        :
        settings.batteryIgnored ?
            'Aman: aplikasi dikecualikan dari penghemat baterai.'
            :
            'Belum dikecualikan: unduhan bisa dimatikan sistem saat layar mati.';

    return (
        <React.Fragment>
            <Row rowId={'dlFolder'} label={'Folder unduhan'} description={`${shortPath(settings.dir) || '-'}${settings.custom ? '' : ' (bawaan)'}`} variant={'thin'}>
                <RowButton label={'Pilih folder'} onClick={pickFolder} />
            </Row>
            {
                settings.custom ?
                    <Row rowId={'dlFolderReset'} label={'Folder bawaan'} description={shortPath(settings.defaultDir)} variant={'thin'}>
                        <RowButton label={'Pakai folder bawaan'} onClick={resetFolder} />
                    </Row>
                    :
                    null
            }
            <Row rowId={'dlBackground'} label={'Run in background'} description={'Unduhan tetap jalan saat aplikasi ditutup / layar mati (notifikasi progres tampil).'} variant={'thin'}>
                <Toggle aria-label={'Run in background'} checked={settings.background !== false} onClick={toggleBackground} />
            </Row>
            <Row rowId={'dlBattery'} label={'Optimasi baterai'} description={batteryText} variant={'end'}>
                <RowButton label={settings.batteryIgnored ? 'Periksa pengaturan baterai' : 'Kecualikan dari penghemat baterai'} onClick={checkBattery} />
            </Row>
            {message ? <div role={'status'} style={{ padding: '0.5rem 1rem', color: '#aaa' }}>{message}</div> : null}
        </React.Fragment>
    );
};

// Menu titik tiga engine KataKlik dipindah ke sini (paling bawah Settings). Tiap tombol membuka layar engine native.
const Engine = () => (
    <React.Fragment>
        <Group title={'Download Manager'}>
            <Row rowId={'engineDownloads'} variant={'thin'}>
                <RowButton label={'Buka Download Manager'} onClick={open('downloads')} />
            </Row>
            <DownloadSettings />
        </Group>
        <Group title={'Engine'}>
            <Row rowId={'engineServer'} variant={'thin'}>
                <RowButton label={'TorrServer (pasang, update, cache, limit)'} onClick={open('server')} />
            </Row>
            <Row rowId={'engineSettings'} variant={'thin'}>
                <RowButton label={'Pengaturan player (terjemahan, tampilan, subtitle)'} onClick={open('settings')} />
            </Row>
            <Row rowId={'engineVocab'} variant={'end'}>
                <RowButton label={'Riwayat kata (ketuk-kata)'} onClick={open('vocab')} />
            </Row>
        </Group>
    </React.Fragment>
);

export default Engine;
