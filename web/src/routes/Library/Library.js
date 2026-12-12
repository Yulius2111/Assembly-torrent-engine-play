// Copyright (C) 2017-2023 Smart code 203358507

const React = require('react');
const { useTranslation } = require('react-i18next');
const { useLocation, useParams, useNavigate } = require('react-router');
const { useSearchParams } = require('react-router-dom');
const PropTypes = require('prop-types');
const classnames = require('classnames');
const NotFound = require('stremio/routes/NotFound');
const { useProfile, useNotifications, useOnScrollToBottom, withCoreSuspender } = require('stremio/common');
const { default: toPath } = require('stremio-router/toPath');
const { DelayedRenderer, Image, MainNavBars, LibItem } = require('stremio/components');
const { default: Placeholder } = require('./Placeholder');
const { default: SegmentedControl } = require('stremio/components/SegmentedControl');
const { default: UnduhanList } = require('./UnduhanList');
const { default: OfflineList } = require('./OfflineList');
const { readLibraryPrefs } = require('stremio/common/libraryPrefs');
const useLibrary = require('./useLibrary');
const useSelectableInputs = require('./useSelectableInputs');
const styles = require('./styles');

const SCROLL_TO_BOTTOM_TRESHOLD = 400;
const LIBRARY_TABS = [
    { value: 'library', label: 'Library' },
    { value: 'offline', label: 'Offline' },
    { value: 'unduhan', label: 'Unduhan' }
];
const readTab = () => {
    try { return sessionStorage.getItem('v3LibTab') || 'library'; } catch (_) { return 'library'; }
};

function withModel(Library) {
    const LibraryWithModel = () => {
        const location = useLocation();
        const model = React.useMemo(() => {
            return typeof location.pathname === 'string' ?
                location.pathname.match('/library') ?
                    'library'
                    :
                    location.pathname.match('/continuewatching') ?
                        'continue_watching'
                        :
                        null
                :
                null;
        }, [location?.pathname]);

        if (model === null) return <NotFound />;

        return <Library model={model} />;
    };
    LibraryWithModel.displayName = 'LibraryWithModel';
    return LibraryWithModel;
}

const Library = ({ model }) => {
    const { type } = useParams();
    const urlParams = React.useMemo(() => ({
        type
    }), [type]);
    const [queryParams] = useSearchParams();
    const navigate = useNavigate();
    const { t } = useTranslation();
    const profile = useProfile();
    const notifications = useNotifications();
    const [library, loadNextPage] = useLibrary(model, urlParams, queryParams);
    const [typeSelect, , hasNextPage] = useSelectableInputs(library);
    const scrollContainerRef = React.useRef(null);
    const [tab, setTab] = React.useState(readTab);
    const onTabSelect = React.useCallback((value) => {
        setTab(value);
        try { sessionStorage.setItem('v3LibTab', value); } catch (_) { return; }
    }, []);
    const showTabs = model === 'library';
    const activeTab = showTabs ? tab : 'library';
    // Tipe & urutan Library kini dipilih di Settings; diterapkan saat Library dibuka tanpa pilihan di URL.
    const prefsAppliedRef = React.useRef(false);
    React.useEffect(() => {
        if (model !== 'library' || prefsAppliedRef.current) return;
        prefsAppliedRef.current = true;
        if (queryParams.has('sort')) return;
        const prefs = readLibraryPrefs();
        const nextType = urlParams.type || prefs.type;
        if (!prefs.sort && nextType === (urlParams.type || '')) return;
        navigate(`/library${nextType ? `/${nextType}` : ''}${prefs.sort ? `?sort=${prefs.sort}` : ''}`, { replace: true });
    }, []);
    const onScrollToBottom = React.useCallback(() => {
        if (hasNextPage) {
            loadNextPage();
        }
    }, [hasNextPage, loadNextPage]);
    const onScroll = useOnScrollToBottom(onScrollToBottom, SCROLL_TO_BOTTOM_TRESHOLD);
    React.useLayoutEffect(() => {
        if (scrollContainerRef.current !== null && library.selected && library.selected.request.page === 1 && library.catalog.length !== 0) {
            scrollContainerRef.current.scrollTop = 0;
        }
    }, [profile.auth, library.selected]);
    React.useEffect(() => {
        if (!library.selected?.type && typeSelect.value) {
            navigate(toPath(typeSelect.value));
        }
    }, [typeSelect.value, library.selected]);
    return (
        <MainNavBars className={styles['library-container']} route={model}>
            {
                activeTab === 'library' && profile.auth === null ?
                    <Placeholder />
                    :
                    <div className={styles['library-content']}>
                        {
                            showTabs ?
                                <div className={styles['selectable-inputs-container']}>
                                    <SegmentedControl
                                        className={styles['library-tabs']}
                                        options={LIBRARY_TABS}
                                        value={tab}
                                        ariaLabel={'Library'}
                                        stretch={true}
                                        onSelect={onTabSelect}
                                    />
                                </div>
                                :
                                null
                        }
                        {
                            activeTab === 'unduhan' ?
                                <UnduhanList />
                                :
                                activeTab === 'offline' ?
                                    <OfflineList />
                                    :
                                    null
                        }
                        {
                            activeTab !== 'library' ?
                                null
                                :
                            library.selected === null ?
                                <DelayedRenderer delay={500}>
                                    <div className={styles['message-container']}>
                                        <Image
                                            className={styles['image']}
                                            src={require('/assets/images/empty.png')}
                                            alt={' '}
                                        />
                                        <div className={styles['message-label']}>{model === 'library' ? t('LIBRARY_NOT_LOADED') : t('BOARD_CONTINUE_WATCHING_NOT_LOADED')}</div>
                                    </div>
                                </DelayedRenderer>
                                :
                                library.catalog.length === 0 ?
                                    <div className={styles['message-container']}>
                                        <Image
                                            className={styles['image']}
                                            src={require('/assets/images/empty.png')}
                                            alt={' '}
                                        />
                                        <div className={styles['message-label']}>{model === 'library' ? t('LIBRARY_EMPTY') : t('BOARD_CONTINUE_WATCHING_EMPTY')}</div>
                                    </div>
                                    :
                                    <div ref={scrollContainerRef} className={classnames(styles['meta-items-container'], 'animation-fade-in')} onScroll={onScroll}>
                                        {
                                            library.catalog.map((libItem, index) => (
                                                <LibItem
                                                    {...libItem}
                                                    key={index}
                                                    notifications={notifications}
                                                    removable={model === 'library'}
                                                    detailsVideosFirst={model === 'library'}
                                                />
                                            ))
                                        }
                                    </div>
                        }
                    </div>
            }
        </MainNavBars>
    );
};

Library.propTypes = {
    model: PropTypes.oneOf(['library', 'continue_watching']),
};

const LibraryFallback = ({ model }) => (
    <MainNavBars className={styles['library-container']} route={model} />
);

LibraryFallback.propTypes = Library.propTypes;

module.exports = withModel(withCoreSuspender(Library, LibraryFallback));
