const VALID_TABS = new Set(['home', 'search', 'library', 'settings']);
const VALID_SUBTABS = new Set(['playlists', 'favorites', 'history', 'offline']);
const VALID_SEARCH_FILTERS = new Set(['TRACKS', 'PLAYLISTS', 'ARTISTS', 'LOCAL']);

export function parseNavHash(hashStr = '') {
  const raw = String(hashStr || '').replace(/^#/, '').trim();
  if (!raw) return null;
  const params = new URLSearchParams(raw);
  const tab = params.get('tab');
  if (!tab || !VALID_TABS.has(tab)) return null;

  const out = { activeTab: tab };
  const sub = params.get('sub');
  if (sub && VALID_SUBTABS.has(sub)) {
    out.librarySubtab = sub;
  }
  const pid = params.get('playlist');
  if (pid && /^\d+$/.test(pid)) {
    out.selectedPlaylistId = Number(pid);
  }
  const filter = params.get('filter');
  if (filter && VALID_SEARCH_FILTERS.has(filter)) {
    out.searchFilter = filter;
  }
  const q = params.get('q');
  if (typeof q === 'string' && q.trim()) {
    out.searchQuery = q.trim().slice(0, 160);
  }
  const mood = params.get('mood');
  if (typeof mood === 'string' && mood.trim()) {
    out.homeMood = mood.trim().slice(0, 40);
  }
  if (params.get('player') === '1') {
    out.playerExpanded = true;
  }
  return out;
}

export function buildNavHash(state) {
  const tab = VALID_TABS.has(state?.activeTab) ? state.activeTab : 'home';
  const params = new URLSearchParams();
  params.set('tab', tab);

  if (tab === 'home' && state?.homeMood && state.homeMood !== 'ALL') {
    params.set('mood', state.homeMood);
  } else if (tab === 'library') {
    if (state?.selectedPlaylistId) {
      params.set('playlist', String(state.selectedPlaylistId));
    } else if (state?.librarySubtab && VALID_SUBTABS.has(state.librarySubtab) && state.librarySubtab !== 'playlists') {
      params.set('sub', state.librarySubtab);
    }
  } else if (tab === 'search') {
    if (state?.searchFilter && VALID_SEARCH_FILTERS.has(state.searchFilter) && state.searchFilter !== 'TRACKS') {
      params.set('filter', state.searchFilter);
    }
    if (state?.searchQuery && !state?.selectedArtist) {
      params.set('q', state.searchQuery.trim().slice(0, 120));
    }
  }

  if (state?.playerExpanded) {
    params.set('player', '1');
  }
  return `#${params.toString()}`;
}

export function reconcileNavigationState(state, playlists = []) {
  if (!state || typeof state !== 'object') {
    return { title: 'Sonora', backAction: null, activePlaylist: null };
  }
  if (!VALID_TABS.has(state.activeTab)) {
    state.activeTab = 'home';
  }
  if (!VALID_SUBTABS.has(state.librarySubtab)) {
    state.librarySubtab = 'playlists';
  }
  if (!VALID_SEARCH_FILTERS.has(state.searchFilter)) {
    state.searchFilter = 'TRACKS';
  }

  if (state.activeTab !== 'library') {
    state.selectedPlaylistId = null;
    state.playlistEditMode = false;
  }
  if (state.activeTab !== 'search') {
    state.selectedArtist = null;
  }

  let activePlaylist = null;
  if (state.activeTab === 'library' && state.selectedPlaylistId != null) {
    activePlaylist = (Array.isArray(playlists) ? playlists : []).find(
      (p) => p?.id === state.selectedPlaylistId
    ) || null;
    if (!activePlaylist) {
      state.selectedPlaylistId = null;
      state.playlistFilter = '';
      state.playlistEditMode = false;
    }
  }

  const titles = {
    home: 'Главная',
    search: 'Поиск',
    library: 'Медиатека',
    settings: 'Настройки'
  };

  if (activePlaylist) {
    return {
      title: activePlaylist.name || 'Плейлист',
      backAction: 'close-playlist',
      activePlaylist
    };
  }

  if (state.activeTab === 'search' && state.selectedArtist) {
    return {
      title: state.selectedArtist.title || 'Исполнитель',
      backAction: 'close-artist',
      activePlaylist: null
    };
  }

  return {
    title: titles[state.activeTab] || 'Sonora',
    backAction: null,
    activePlaylist: null
  };
}

export function applyDocumentTheme(mode, doc = typeof document !== 'undefined' ? document : null) {
  if (!doc?.documentElement) return;
  const html = doc.documentElement;
  if (mode === 'LIGHT') html.setAttribute('data-theme', 'light');
  else if (mode === 'DARK') html.setAttribute('data-theme', 'dark');
  else html.setAttribute('data-theme', 'auto');

  const metas = Array.from(doc.querySelectorAll?.('meta[name="theme-color"]') || []);
  const lightMeta = metas.find(
    (m) => m.dataset?.themeRole === 'light' || String(m.content || '').toUpperCase() === '#F2F2F7'
  );
  const darkMeta = metas.find(
    (m) => m.dataset?.themeRole === 'dark' || String(m.content || '').toUpperCase() === '#000000'
  );
  if (lightMeta?.dataset) lightMeta.dataset.themeRole = 'light';
  if (darkMeta?.dataset) darkMeta.dataset.themeRole = 'dark';

  if (mode === 'LIGHT') {
    lightMeta?.removeAttribute?.('media');
    darkMeta?.setAttribute?.('media', 'not all');
  } else if (mode === 'DARK') {
    darkMeta?.removeAttribute?.('media');
    lightMeta?.setAttribute?.('media', 'not all');
  } else {
    lightMeta?.setAttribute?.('media', '(prefers-color-scheme: light)');
    darkMeta?.setAttribute?.('media', '(prefers-color-scheme: dark)');
  }
}
