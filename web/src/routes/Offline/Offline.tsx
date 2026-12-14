import React from 'react';
import { MainNavBars } from 'stremio/components';
import OfflineList from '../Library/OfflineList';
import libraryStyles from '../Library/styles.less';

// Halaman Offline (tab bawah, ikon folder): pustaka video lokal. Dulu tab "Offline" di dalam Library.
const Offline = () => (
    <MainNavBars className={libraryStyles['library-container']} route={'offline'}>
        <div className={libraryStyles['library-content']}>
            <OfflineList />
        </div>
    </MainNavBars>
);

export default Offline;
