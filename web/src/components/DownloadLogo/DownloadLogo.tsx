import React, { useState } from 'react';

// Id gradient harus unik per instance: halaman lain yang disembunyikan (display:none) tetap ada di DOM,
// dan gradient di dalamnya tidak bisa dipakai oleh SVG di halaman yang tampil (logo jadi kosong).
let counter = 0;

type Props = {
    size?: string,
    className?: string,
};

// Logo Unduhan: SVG inline kecil (menggantikan logo PNG).
const DownloadLogo = ({ size = '2rem', className }: Props) => {
    const [id] = useState(() => 'dlLogoGrad' + (counter++));
    return (
    <svg className={className} width={size} height={size} viewBox={'0 0 24 24'} style={{ display: 'block' }} aria-hidden={'true'}>
        <defs>
            <linearGradient id={id} x1={'0'} y1={'1'} x2={'1'} y2={'0'}>
                <stop offset={'0'} stopColor={'#3b3bdb'} />
                <stop offset={'1'} stopColor={'#9328e6'} />
            </linearGradient>
        </defs>
        <rect x={'9.2'} y={'1.4'} width={'5.6'} height={'1.5'} rx={'0.75'} fill={`url(#${id})`} />
        <polygon
            points={'9.2,4.6 14.8,4.6 14.8,11 18.6,7.2 21.4,10 12,19.4 2.6,10 5.4,7.2 9.2,11'}
            fill={`url(#${id})`}
            stroke={`url(#${id})`}
            strokeWidth={'0.9'}
            strokeLinejoin={'round'}
        />
        <rect x={'1'} y={'20.8'} width={'22'} height={'2'} rx={'1'} fill={`url(#${id})`} />
    </svg>
    );
};

export default DownloadLogo;
