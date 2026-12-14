// Copyright (C) 2017-2023 Smart code 203358507

import React, { memo } from 'react';
import classnames from 'classnames';
import { useRouteActive } from 'stremio/common/useRouteFocused';
import { VerticalNavBar, HorizontalNavBar } from 'stremio/components/NavBar';
import { useContentGamepadNavigation, useVerticalNavGamepadNavigation } from 'stremio/services/GamepadNavigation';
import styles from './MainNavBars.less';

type Props = {
    className: string,
    route?: string,
    query?: string,
    children?: React.ReactNode,
    backButton?: boolean,
};

// Tab bawah: Board, Discover, Library, Offline (ikon folder), Unduhan (pojok kanan bawah). Calendar kini tab di dalam Library;
// Addons dipindah ke Settings. Tab Settings tetap ada untuk sidebar layar lebar (disembunyikan di HP oleh CSS).
const TABS = [
    { id: 'board', label: 'Board', icon: 'home', href: '/' },
    { id: 'discover', label: 'Discover', icon: 'discover', href: '/discover' },
    { id: 'library', label: 'Library', icon: 'library', href: '/library' },
    { id: 'offline', label: 'Offline', icon: 'offline', href: '/offline' },
    { id: 'downloads', label: 'DOWNLOADS', icon: 'downloads', href: '/downloads' },
    { id: 'settings', label: 'SETTINGS', icon: 'settings', href: '/settings' },
];

let sidebarFocused = false;

const MainNavBars = memo(({ className, route, query, children, backButton = false }: Props) => {
    const routeActive = useRouteActive();
    const navRef = React.useRef<HTMLElement | null>(null);
    const contentRef = React.useRef(null);

    // Calendar adalah tab di dalam Library, jadi tab Library yang menyala.
    const navRoute = route === 'continue_watching' || route === 'calendar' ? 'library' : (route ?? '');
    useContentGamepadNavigation(contentRef, navRoute);
    useVerticalNavGamepadNavigation(navRef, navRoute);

    React.useLayoutEffect(() => {
        const nav = navRef.current;
        if (!routeActive || !nav) return;
        if (sidebarFocused) {
            nav.querySelector<HTMLElement>('a.selected')?.focus({ preventScroll: true });
        }
        return () => {
            sidebarFocused = nav.querySelector(':focus-visible') !== null;
        };
    }, [routeActive]);

    return (
        <div className={classnames(className, styles['main-nav-bars-container'])}>
            <HorizontalNavBar
                className={styles['horizontal-nav-bar']}
                route={route}
                query={query}
                backButton={backButton}
                searchBar={true}
                fullscreenButton={true}
                navMenu={true}
            />
            <VerticalNavBar
                ref={navRef}
                className={styles['vertical-nav-bar']}
                selected={navRoute}
                tabs={TABS}
            />
            <div ref={contentRef} className={styles['nav-content-container']}>{children}</div>
        </div>
    );
});

export default MainNavBars;
