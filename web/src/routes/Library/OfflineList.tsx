import React from 'react';
import OfflineView from './offline/OfflineView';
import styles from './UnduhanList.less';

// Pembatas error: kalau pustaka lokal bermasalah, hanya tab ini yang terdampak.
class OfflineBoundary extends React.Component<{ children: React.ReactNode }, { failed: boolean }> {
    state = { failed: false };

    static getDerivedStateFromError() {
        return { failed: true };
    }

    render() {
        return this.state.failed ?
            <div className={styles['empty']}>Pustaka lokal gagal dimuat. Bagian lain tetap normal.</div>
            :
            this.props.children;
    }
}

const OfflineList = () => (
    <OfflineBoundary>
        <OfflineView />
    </OfflineBoundary>
);

export default OfflineList;
