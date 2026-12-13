import React from 'react';
import Icon from '@stremio/stremio-icons/react';
import { removeUnduhan, useUnduhan } from 'stremio/common/unduhan';
import styles from './UnduhanList.less';

// Antrean Unduhan: magnet hasil geser-kanan. Urutan dari atas = giliran diproses (yang baru masuk di paling bawah). Ikon play diganti X merah (hapus dari daftar).
const UnduhanList = ({ quiet = false }: { quiet?: boolean }) => {
    const items = useUnduhan();

    const open = (magnet: string) => {
        if ((window as any).StremioNative) {
            window.dispatchEvent(new CustomEvent('extopen', { detail: magnet }));
        } else {
            window.location.href = magnet;
        }
    };

    if (items.length === 0) {
        if (quiet) return null;
        return <div className={styles['empty']}>Belum ada unduhan. Geser sebuah stream ke kanan sampai lewat 50% untuk memasukkannya ke antrean.</div>;
    }

    return (
        <div className={styles['unduhan-list']}>
            {
                items.map((item) => (
                    <div key={item.id} className={styles['item']} onClick={() => open(item.magnet)}>
                        <div className={styles['info']}>
                            <div className={styles['title']}>{item.title}</div>
                            {item.description ? <div className={styles['description']}>{item.description}</div> : null}
                        </div>
                        <div
                            className={styles['remove']}
                            role={'button'}
                            aria-label={'Hapus dari Unduhan'}
                            onClick={(event) => { event.stopPropagation(); removeUnduhan(item.id); }}
                        >
                            <Icon className={styles['icon']} name={'close'} />
                        </div>
                    </div>
                ))
            }
        </div>
    );
};

export default UnduhanList;
