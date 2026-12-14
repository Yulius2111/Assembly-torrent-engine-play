import React from 'react';

type Props = {
    className?: string,
    selected?: boolean,
};

// Ikon tab Offline: folder terisi saat aktif, folder garis (outline) saat tidak aktif. Warna mengikuti `color` (currentColor).
const FolderIcon = ({ className, selected = false }: Props) => (
    <svg className={className} viewBox={'0 0 24 24'} aria-hidden={'true'}>
        {
            selected ?
                <>
                    <path fill={'currentColor'} d={'M2.5 6.2A2.2 2.2 0 0 1 4.7 4h4.1c.5 0 1 .2 1.3.6L11.3 6h7.9a2.2 2.2 0 0 1 2.2 2.2v.3H2.5z'} />
                    <path fill={'currentColor'} d={'M2.5 10.2h18.9v7.6a2.2 2.2 0 0 1-2.2 2.2H4.7a2.2 2.2 0 0 1-2.2-2.2z'} />
                </>
                :
                <>
                    <path fill={'none'} stroke={'currentColor'} strokeWidth={'1.8'} strokeLinejoin={'round'} d={'M2.9 6.4c0-.9.7-1.6 1.6-1.6h4.1c.4 0 .8.2 1.1.5L11 6.9h8.4c.9 0 1.6.7 1.6 1.6v9.2c0 .9-.7 1.6-1.6 1.6H4.5c-.9 0-1.6-.7-1.6-1.6z'} />
                    <path fill={'none'} stroke={'currentColor'} strokeWidth={'1.8'} strokeLinecap={'round'} d={'M2.9 9.9h18.2'} />
                </>
        }
    </svg>
);

export default FolderIcon;
