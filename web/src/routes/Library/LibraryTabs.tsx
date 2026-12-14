import React, { useCallback } from 'react';
import { useNavigate } from 'react-router';
import SegmentedControl from 'stremio/components/SegmentedControl';

const OPTIONS = [
    { value: 'library', label: 'Library' },
    { value: 'calendar', label: 'Calendar' },
];

type Props = {
    className?: string,
    value: 'library' | 'calendar',
};

// Tab atas halaman Library: Library | Calendar. Calendar menempati posisi bekas tab Offline (Offline kini tab bawah).
const LibraryTabs = ({ className, value }: Props) => {
    const navigate = useNavigate();
    const onSelect = useCallback((next: string) => {
        if (next === value) return;
        navigate(next === 'calendar' ? '/calendar' : '/library');
    }, [value, navigate]);

    return (
        <SegmentedControl
            className={className}
            options={OPTIONS}
            value={value}
            ariaLabel={'Library'}
            stretch={true}
            onSelect={onSelect}
        />
    );
};

export default LibraryTabs;
