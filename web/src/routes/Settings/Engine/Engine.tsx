import React from 'react';
import { Group, Row, RowButton } from '../components';

const native = () => (window as any).StremioNative;
const open = (screen: string) => () => { try { native().openEngine(screen); } catch (_) { /* di luar app Android */ } };

// Menu titik tiga engine KataKlik dipindah ke sini (paling bawah Settings). Tiap tombol membuka layar engine native.
const Engine = () => (
    <React.Fragment>
        <Group title={'Download Manager'}>
            <Row rowId={'engineDownloads'} variant={'end'}>
                <RowButton label={'Buka Download Manager'} onClick={open('downloads')} />
            </Row>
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
