import React from 'react';
import classNames from 'classnames';
import Icon from '@stremio/stremio-icons/react';
import { removeUnduhan, useUnduhan } from 'stremio/common/unduhan';
import type { UnduhanItem } from 'stremio/common/unduhan';
import useLongPress from '../Downloads/useLongPress';
import styles from './UnduhanList.less';

type SelectionProps = {
    selecting: boolean,
    selected: Set<string>,
    onToggle: (key: string) => void,
    onStartSelect: (key: string) => void,
};

type RowProps = SelectionProps & { item: UnduhanItem };

const open = (magnet: string) => {
    if ((window as any).StremioNative) {
        window.dispatchEvent(new CustomEvent('extopen', { detail: magnet }));
    } else {
        window.location.href = magnet;
    }
};

const Row = ({ item, selecting, selected, onToggle, onStartSelect }: RowProps) => {
    const key = 'q:' + item.id;
    const checked = selected.has(key);
    const { handlers, consumeClick } = useLongPress(() => { if (!selecting) onStartSelect(key); });

    const onClick = () => {
        if (consumeClick()) return;
        if (selecting) onToggle(key);
        else open(item.magnet);
    };

    return (
        <div {...handlers} className={classNames(styles['item'], { [styles['selecting']]: selecting, [styles['checked']]: checked })} onClick={onClick}>
            {selecting ? <div className={styles['check']} aria-checked={checked} role={'checkbox'}>{checked ? '✓' : ''}</div> : null}
            <div className={styles['info']}>
                <div className={styles['title']}>{item.title}</div>
                {item.description ? <div className={styles['description']}>{item.description}</div> : null}
            </div>
            {
                selecting ?
                    null
                    :
                    <div
                        className={styles['remove']}
                        role={'button'}
                        aria-label={'Hapus dari Unduhan'}
                        onClick={(event) => { event.stopPropagation(); removeUnduhan(item.id); }}
                        onPointerDown={(event) => event.stopPropagation()}
                    >
                        <Icon className={styles['icon']} name={'close'} />
                    </div>
            }
        </div>
    );
};

// Antrean Unduhan: magnet hasil geser-kanan. Urutan dari atas = giliran diproses (yang baru masuk di paling bawah).
// Tekan lama sebuah item = masuk mode multi-pilih (dikelola halaman Unduhan).
const UnduhanList = ({ quiet = false, selecting = false, selected = new Set<string>(), onToggle = () => undefined, onStartSelect = () => undefined }: { quiet?: boolean } & Partial<SelectionProps>) => {
    const items = useUnduhan();

    if (items.length === 0) {
        if (quiet) return null;
        return <div className={styles['empty']}>Belum ada unduhan. Geser sebuah stream ke kanan sampai lewat 50% untuk memasukkannya ke antrean.</div>;
    }

    return (
        <div className={styles['unduhan-list']}>
            {items.map((item) => <Row key={item.id} item={item} selecting={selecting} selected={selected} onToggle={onToggle} onStartSelect={onStartSelect} />)}
        </div>
    );
};

export default UnduhanList;
