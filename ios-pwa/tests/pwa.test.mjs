import test from 'node:test';
import assert from 'node:assert/strict';

import fs from 'node:fs/promises';
import path from 'node:path';
import {
  BackupCipher,
  buildBackupPayload,
  escapeHtml,
  formatUserErrorRu,
  hashPasswordWithSalt,
  normalizeBackupPayload,
  parseExternalYouTubeImport,
  parseTrackVersionInfo,
  sanitizeHttpsUrl,
  verifyPasswordHash
} from '../src/security.js';
import {
  extractChannelQuery,
  extractPlaylistId,
  extractVideoId,
  parseLrcLines,
  parseLyricsTrackQuery,
  resolveEffectiveQuality,
  selectBestIosAudioStream,
  SonoraApi
} from '../src/api.js';
import {
  buildAccountAuthModalHtml,
  buildAddToPlaylistModalHtml,
  buildAddTracksPickerModalHtml,
  buildDeletePlaylistModalHtml,
  buildRenamePlaylistModalHtml
} from '../src/modals.js';
import { applyDocumentTheme, buildNavHash, parseNavHash, reconcileNavigationState } from '../src/navigation.js';
import { SonoraOfflineManager, buildSafeAudioFilename, formatBytesRu } from '../src/offline.js';
import { SonoraPlayer } from '../src/player.js';
import {
  ImplicitSignalType,
  MoodCategory,
  SmartRecommendationEngine,
  TrackMoodProfiler,
  diversifyRecommendations,
  groupTrackVersions
} from '../src/recommendations.js';
import { SonoraStorage, getTimeOfDayBucket } from '../src/storage.js';

test('BackupCipher encrypts and decrypts with Android-compatible sonora-enc:v1 envelope', async () => {
  const sample = JSON.stringify({
    version: 2,
    exportedAt: 1730000000000,
    favorites: [{ id: 'dQw4w9WgXcQ', title: 'Test', artist: 'Artist', durationSeconds: 212 }],
    history: [],
    playlists: []
  });

  const encrypted = await BackupCipher.encrypt(sample, 'Secret123!');
  assert.equal(BackupCipher.isEncryptedBackup(encrypted), true);

  const parsed = JSON.parse(encrypted);
  assert.equal(parsed.format, 'sonora-enc:v1');
  assert.equal(parsed.kdf, 'PBKDF2WithHmacSHA256');
  assert.equal(parsed.iterations, 120000);

  const decrypted = await BackupCipher.decrypt(encrypted, 'Secret123!');
  assert.equal(decrypted, sample);

  await assert.rejects(() => BackupCipher.decrypt(encrypted, 'WrongPassword'));

  parsed.ciphertext = `${parsed.ciphertext.slice(0, -4)}AAAA`;
  await assert.rejects(() => BackupCipher.decrypt(JSON.stringify(parsed), 'Secret123!'));
});

test('sanitizeHttpsUrl blocks HTTP and dangerous URI schemes while normalizing HTTPS', () => {
  assert.equal(sanitizeHttpsUrl('https://music.youtube.com/watch?v=abc'), 'https://music.youtube.com/watch?v=abc');
  assert.equal(sanitizeHttpsUrl('//i.ytimg.com/vi/abc/hqdefault.jpg'), 'https://i.ytimg.com/vi/abc/hqdefault.jpg');
  assert.equal(sanitizeHttpsUrl('http://insecure.example.com/stream.m4a'), null);
  assert.equal(sanitizeHttpsUrl('javascript:alert(1)'), null);
  assert.equal(sanitizeHttpsUrl('data:text/html,<script>alert(1)</script>'), null);
  assert.equal(sanitizeHttpsUrl(''), null);
});

test('escapeHtml neutralizes HTML injection characters', () => {
  assert.equal(
    escapeHtml(`<img src=x onerror="alert('xss')">`),
    '&lt;img src=x onerror=&quot;alert(&#39;xss&#39;)&quot;&gt;'
  );
});

test('normalizeBackupPayload and SonoraStorage import/export round-trip Android backups', async () => {
  const androidV2 = {
    version: 2,
    exportedAt: 1730000000000,
    favorites: [
      {
        id: 'abc123def45',
        title: 'Track One',
        artist: 'Artist A',
        durationSeconds: 185,
        thumbnailUrl: 'http://bad.example.com/cover.jpg'
      }
    ],
    history: [],
    playlists: [
      {
        name: 'Roadtrip',
        description: 'Night drive',
        tracks: [{ id: 'xyz987uvw12', title: 'Track Two', artist: 'Artist B', durationSeconds: 200 }],
        youtubePlaylistId: 'PL1234567890'
      }
    ],
    searchHistory: ['lofi', '<script>']
  };

  const normalized = normalizeBackupPayload(androidV2);
  assert.equal(normalized.favorites[0].thumbnailUrl, '');
  assert.equal(normalized.playlists[0].youtubePlaylistId, 'PL1234567890');

  const storage = new SonoraStorage();
  await storage.init();
  const stats = await storage.importBackupObject(androidV2);
  assert.equal(stats.tracksRestored, 1);
  assert.equal(stats.playlistsRestored, 1);

  await storage.recordTrackPlayStart({
    id: 'abc123def45',
    title: 'Track One',
    artist: 'Artist A',
    album: 'Debut LP',
    year: 2021,
    genre: 'Electronic',
    moodTags: ['energetic', 'workout'],
    tempoBpm: 128,
    durationSeconds: 185
  });
  await storage.saveAffinityEntity({
    trackId: 'abc123def45',
    normalizedArtist: 'artist a',
    moodName: MoodCategory.ENERGETIC,
    tempoName: 2,
    affinityScore: 4,
    lastInteractedAt: 1730000000000
  });

  const exported = storage.exportBackupObject();
  assert.equal(exported.version, 4);
  assert.equal(exported.favorites.length, 1);
  assert.equal(exported.playlists[0].name, 'Roadtrip');
  assert.equal(exported.trackStats['abc123def45'].album, 'Debut LP');
  assert.equal(exported.trackStats['abc123def45'].year, 2021);
  assert.deepEqual(exported.trackStats['abc123def45'].moodTags, ['energetic', 'workout']);
  assert.equal(exported.trackStats['abc123def45'].tempoBpm, 128);
  assert.equal(exported.affinities.length, 1);

  const storage2 = new SonoraStorage();
  await storage2.init();
  await storage2.importBackupObject(exported);
  assert.equal(storage2.trackStats['abc123def45']?.playCount, 1);
  assert.equal(storage2.trackStats['abc123def45']?.genre, 'Electronic');
  assert.deepEqual(storage2.trackStats['abc123def45']?.moodTags, ['energetic', 'workout']);
  assert.equal(storage2.trackStats['abc123def45']?.tempoBpm, 128);
  assert.equal(storage2.affinities.length, 1);
});

test('parseExternalYouTubeImport parses sonora-yt-sync:v1, Takeout watch-history.json, and Takeout CSV', () => {
  const syncJson = JSON.stringify({
    format: 'sonora-yt-sync:v1',
    account: { id: '@test', name: 'Test User', avatarUrl: 'https://lh3.googleusercontent.com/a.jpg' },
    likedTracks: [{ id: 'dQw4w9WgXcQ', title: 'Liked Song', artist: 'Artist' }],
    historyTracks: [{ id: '1N8hOpMqvYs', title: 'Recent Song', artist: 'Artist 2' }],
    playlists: [{ id: 'PL12345678', name: 'Workout', tracks: [{ id: 'dQw4w9WgXcQ', title: 'Liked Song', artist: 'Artist' }] }]
  });
  const syncParsed = parseExternalYouTubeImport(syncJson);
  assert.equal(syncParsed.kind, 'yt_sync');
  assert.equal(syncParsed.account.name, 'Test User');
  assert.equal(syncParsed.likedTracks.length, 1);
  assert.equal(syncParsed.playlists[0].name, 'Workout');

  const takeoutJson = JSON.stringify([
    { title: 'Watched Midnight City', titleUrl: 'https://www.youtube.com/watch?v=dQw4w9WgXcQ', subtitles: [{ name: 'M83 - Topic' }] }
  ]);
  const takeoutParsed = parseExternalYouTubeImport(takeoutJson);
  assert.equal(takeoutParsed.historyTracks.length, 1);
  assert.equal(takeoutParsed.historyTracks[0].title, 'Midnight City');
  assert.equal(takeoutParsed.historyTracks[0].artist, 'M83');

  const csvText = [
    'Video ID,Playlist Video Creation Timestamp,Title,Channel',
    'dQw4w9WgXcQ,2026-01-01T00:00:00Z,"Song, Quoted",Artist X',
    '1N8hOpMqvYs,2026-01-02T00:00:00Z,Another Song,Artist Y'
  ].join('\n');
  const csvParsed = parseExternalYouTubeImport(csvText, 'My Takeout Mix');
  assert.equal(csvParsed.playlists[0].name, 'My Takeout Mix');
  assert.equal(csvParsed.playlists[0].tracks.length, 2);
  assert.equal(csvParsed.playlists[0].tracks[0].title, 'Song, Quoted');
});

test('extractVideoId and extractPlaylistId parse YouTube, YouTube Music, and relative Piped URLs', () => {
  assert.equal(extractVideoId('https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVM'), 'dQw4w9WgXcQ');
  assert.equal(extractVideoId('https://youtu.be/dQw4w9WgXcQ'), 'dQw4w9WgXcQ');
  assert.equal(extractVideoId('https://www.youtube.com/shorts/dQw4w9WgXcQ'), 'dQw4w9WgXcQ');
  assert.equal(extractVideoId('/watch?v=1N8hOpMqvYs'), '1N8hOpMqvYs');
  assert.equal(extractVideoId('/watch?v=1N8hOpMqvYs', { allowBareId: false }), null);
  assert.equal(extractVideoId('not-a-video-url'), null);
  assert.equal(extractVideoId('not-a-video', { allowBareId: false }), null);

  assert.equal(
    extractPlaylistId('https://music.youtube.com/playlist?list=OLAK5uy_n9abcDEF12345'),
    'OLAK5uy_n9abcDEF12345'
  );
  assert.equal(
    extractPlaylistId('/playlist?list=PLXIclLvfETS0GFbNbRpwCgh1CGwO6hLrv'),
    'PLXIclLvfETS0GFbNbRpwCgh1CGwO6hLrv'
  );
  assert.equal(extractPlaylistId('PLabcdefgh123456'), 'PLabcdefgh123456');
});

test('SonoraStorage supports creating/renaming playlists and local profile switching without cookies', async () => {
  const storage = new SonoraStorage();
  await storage.init();
  const pl = await storage.createPlaylist('Favorites Mix', 'Chill');
  await storage.renamePlaylist(pl.id, 'Night Drive', 'Late night vibes');
  const updated = storage.library.playlists.find((p) => p.id === pl.id);
  assert.equal(updated.name, 'Night Drive');
  assert.equal(updated.description, 'Late night vibes');

  await storage.upsertAccount({ id: 'acc1', name: 'Main YT' });
  await storage.upsertAccount({ id: 'acc2', name: 'Brand YT' });
  assert.equal(storage.accounts.length, 2);
  assert.equal(storage.activeAccount.id, 'acc2');

  await storage.switchAccount('acc1');
  assert.equal(storage.activeAccount.id, 'acc1');
  await storage.removeAccount('acc1');
  assert.equal(storage.accounts.length, 1);
  assert.equal(storage.activeAccount.id, 'acc2');
});

test('selectBestIosAudioStream prioritizes M4A/AAC over WebM and respects HTTPS', () => {
  const streams = [
    { url: 'http://cdn.example.com/audio.m4a', mimeType: 'audio/mp4', codec: 'mp4a.40.2', bitrate: 256000 },
    { url: 'https://cdn.example.com/high.webm', mimeType: 'audio/webm', codec: 'opus', bitrate: 160000 },
    { url: 'https://cdn.example.com/med.m4a', mimeType: 'audio/mp4', codec: 'mp4a.40.2', bitrate: 128000 },
    { url: 'https://cdn.example.com/low.m4a', mimeType: 'audio/mp4', codec: 'mp4a.40.2', bitrate: 48000 }
  ];

  const high = selectBestIosAudioStream(streams, null, 'HIGH');
  assert.equal(high?.url, 'https://cdn.example.com/med.m4a');
  assert.equal(high?.isM4aCompatible, true);

  const low = selectBestIosAudioStream(streams, null, 'LOW');
  assert.equal(low?.url, 'https://cdn.example.com/low.m4a');

  const hlsFallback = selectBestIosAudioStream(
    [{ url: 'https://cdn.example.com/opus.webm', mimeType: 'audio/webm', codec: 'opus', bitrate: 128000 }],
    'https://cdn.example.com/playlist.m3u8',
    'HIGH'
  );
  assert.equal(hlsFallback?.url, 'https://cdn.example.com/playlist.m3u8');
});

test('parseLrcLines parses timestamps and sorts lyrics chronologically', () => {
  const lines = parseLrcLines('[01:12.50]Second line\n[00:05.25]First line\n[invalid]Ignored');
  assert.equal(lines.length, 2);
  assert.equal(lines[0].text, 'First line');
  assert.ok(Math.abs(lines[0].timeSeconds - 5.25) < 0.01);
  assert.equal(lines[1].text, 'Second line');
});

test('SmartRecommendationEngine builds personalized mixes and demotes quick-skipped moods', async () => {
  const storage = new SonoraStorage();
  await storage.init();
  const profiler = new TrackMoodProfiler();
  assert.equal(profiler.profile({ title: 'Midnight Synthwave Drive', artist: 'Kavinsky', durationSeconds: 210 }).mood, MoodCategory.NIGHT_SYNTH);
  assert.equal(profiler.profile({ title: 'Lo-Fi Study Beats', artist: 'ChilledCow', durationSeconds: 180 }).mood, MoodCategory.CHILL_FOCUS);

  const engine = new SmartRecommendationEngine({ api: null, storage });
  const lofi1 = { id: 'lofi0000001', title: 'Lo-Fi Rain Study', artist: 'Chill', durationSeconds: 190 };
  const lofi2 = { id: 'lofi0000002', title: 'Lofi Coffee Ambient', artist: 'Chill', durationSeconds: 200 };
  const phonk1 = { id: 'phonk000001', title: 'Gym Phonk Drift', artist: 'Aggressive', durationSeconds: 140 };
  const phonk2 = { id: 'phonk000002', title: 'Workout Hardstyle Bass', artist: 'Aggressive', durationSeconds: 145 };

  await engine.tasteTracker.recordSignal(lofi1, ImplicitSignalType.COMPLETE_PLAY);
  await engine.tasteTracker.recordSignal(phonk1, ImplicitSignalType.QUICK_SKIP);
  await engine.tasteTracker.recordSignal(phonk2, ImplicitSignalType.QUICK_SKIP);

  const reranked = engine.softRerankUpcoming(
    [phonk2, lofi2],
    lofi1,
    [phonk1, phonk2]
  );
  assert.equal(reranked[0].id, lofi2.id);

  const mixes = engine.buildPersonalizedMixes([lofi1, lofi2, phonk1, phonk2]);
  assert.ok(mixes.dailyMixTracks.length >= 2);
  assert.ok(mixes.madeForYou.length >= 1);
});

test('SonoraOfflineManager.downloadTrackWithCandidates prioritizes CORS-friendly URLs without a server', async () => {
  const storage = new SonoraStorage();
  await storage.init();
  const mgr = new SonoraOfflineManager(storage);
  const triedUrls = [];
  mgr.downloadTrack = async (_track, url) => {
    triedUrls.push(url);
    return 4096;
  };
  const bytes = await mgr.downloadTrackWithCandidates(
    { id: 'dQw4w9WgXcQ', title: 'Track', artist: 'Artist' },
    [
      'https://rr1.googlevideo.com/videoplayback',
      'https://invidious.nerdvpn.de/latest_version?id=dQw4w9WgXcQ&itag=140&local=true'
    ]
  );
  assert.equal(bytes, 4096);
  assert.ok(triedUrls[0].includes('local=true'));
  assert.equal(formatBytesRu(0), '0 КБ');
  assert.equal(formatBytesRu(5242880), '5.0 МБ');
});

test('SonoraApi uses zero-server parallel Piped/Invidious/Audius pools and never falls back to youtube_iframe', async () => {
  const originalFetch = globalThis.fetch;
  try {
    globalThis.fetch = async (url) => {
      const s = String(url);
      if (s.includes('piped-instances.kavin.rocks') || s.includes('api.invidious.io')) {
        throw new Error('directory timeout');
      }
      if (s.startsWith('https://custom-piped.example.com/streams/')) {
        return new Response(
          JSON.stringify({
            title: 'Ad-Free Piped Song',
            uploader: 'Artist',
            duration: 180,
            audioStreams: [
              {
                url: 'https://rr1.googlevideo.com/audio.m4a',
                bitrate: 128000,
                mimeType: 'audio/mp4',
                codec: 'mp4a.40.2'
              }
            ]
          }),
          { status: 200 }
        );
      }
      if (s.startsWith('https://invidious.nerdvpn.de/api/v1/videos/')) {
        return new Response(
          JSON.stringify({
            title: 'Invidious Song',
            author: 'Inv Artist',
            lengthSeconds: 200,
            adaptiveFormats: [
              {
                url: 'https://rr2---sn.googlevideo.com/videoplayback?mime=audio/mp4',
                bitrate: '130000',
                type: 'audio/mp4; codecs="mp4a.40.2"',
                encoding: 'aac'
              }
            ]
          }),
          { status: 200 }
        );
      }
      if (s.includes('/suggestions?query=music') || s.includes('/api/v1/stats') || s.includes('/v1/tracks/trending')) {
        return new Response(JSON.stringify({ ok: true }), { status: 200 });
      }
      return new Response(JSON.stringify({ error: 'unavailable' }), { status: 502 });
    };

    const api = new SonoraApi(() => ({
      customApiBaseUrl: 'https://custom-piped.example.com'
    }));

    const pipedInfo = await api.getStreamInfo('dQw4w9WgXcQ', 'HIGH');
    assert.equal(pipedInfo.engine, 'audio');
    assert.equal(pipedInfo.sourceType, 'piped');
    assert.equal(pipedInfo.sourceKey, 'https://custom-piped.example.com');
    assert.ok(pipedInfo.streamCandidates.includes('https://rr1.googlevideo.com/audio.m4a'));

    // Exclude Piped pool -> uses parallel Invidious fallback including local=true M4A route
    const excludePiped = new Set([
      'https://custom-piped.example.com',
      'https://api.piped.private.coffee',
      'https://pipedapi.ducks.party',
      'https://pipedapi.adminforge.de',
      'https://pipedapi.kavin.rocks',
      'https://api.piped.projectsegfau.lt',
      'https://pipedapi.in.projectsegfau.lt',
      'https://pipedapi.r4fo.com',
      'https://pipedapi.moomoo.me',
      'https://pipedapi.ngn.tf'
    ]);
    const invInfo = await api.getStreamInfo('dQw4w9WgXcQ', 'HIGH', { excludeGateways: excludePiped });
    assert.equal(invInfo.engine, 'audio');
    assert.equal(invInfo.sourceType, 'invidious');
    assert.ok(
      invInfo.streamCandidates.some((u) => u.includes('/latest_version?id=dQw4w9WgXcQ&itag=140&local=true'))
    );

    const health = await api.testCatalogHealth();
    assert.equal(health.piped.ok, true);
    assert.equal(health.invidious.ok, true);
    assert.equal(health.audius.ok, true);

    // If all extractors fail, reject instead of falling back to ad-serving YouTube IFrame
    globalThis.fetch = async () => new Response('fail', { status: 502 });
    await assert.rejects(() => api.getStreamInfo('dQw4w9WgXcQ', 'HIGH'));
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('SonoraPlayer primes iOS AudioSession playback, prefetches next track, omits seek skip buttons, and rotates failovers', async () => {
  const { SonoraPlayer } = await import('../src/player.js');
  const storage = new SonoraStorage();
  await storage.init();

  const origNavDescriptor = Object.getOwnPropertyDescriptor(globalThis, 'navigator');
  const registeredActions = [];
  const fakeAudioSession = { type: 'auto' };
  Object.defineProperty(globalThis, 'navigator', {
    configurable: true,
    value: {
      audioSession: fakeAudioSession,
      mediaSession: {
        metadata: null,
        playbackState: 'none',
        setActionHandler(action) {
          registeredActions.push(action);
        },
        setPositionState() {}
      }
    }
  });

  try {
    const listeners = new Map();
    const mockAudio = {
      src: '',
      paused: true,
      currentTime: 0,
      duration: 180,
      playbackRate: 1,
      volume: 1,
      muted: false,
      setAttribute() {},
      addEventListener(type, fn) {
        if (!listeners.has(type)) listeners.set(type, []);
        listeners.get(type).push(fn);
      },
      async emit(type) {
        for (const fn of listeners.get(type) || []) {
          await fn();
        }
      },
      async play() {
        this.paused = false;
      },
      pause() {
        this.paused = true;
      },
      load() {}
    };

    const calls = [];
    const prefetchCalls = [];
    const fakeApi = {
      async getStreamInfo(id, _q, { excludeGateways = new Set() } = {}) {
        if (id === 'trackNext002') {
          prefetchCalls.push(id);
          return {
            engine: 'audio',
            sourceType: 'piped',
            sourceKey: 'gw1',
            streamUrl: 'https://cdn.example/next.m4a',
            streamCandidates: ['https://cdn.example/next.m4a'],
            mimeType: 'audio/mp4'
          };
        }
        calls.push(Array.from(excludeGateways));
        if (!excludeGateways.has('gw1')) {
          return {
            engine: 'audio',
            sourceType: 'piped',
            sourceKey: 'gw1',
            streamUrl: 'https://cdn.example/c1.m4a',
            streamCandidates: ['https://cdn.example/c1.m4a', 'https://cdn.example/c2.m4a'],
            mimeType: 'audio/mp4'
          };
        }
        return {
          engine: 'audio',
          sourceType: 'invidious',
          sourceKey: 'gw2',
          streamUrl: 'https://inv.example/backup.m4a',
          streamCandidates: ['https://inv.example/backup.m4a'],
          mimeType: 'audio/mp4'
        };
      },
      async fetchLyrics() {
        return { synced: [], plain: '', source: '' };
      }
    };

    const player = new SonoraPlayer({
      api: fakeApi,
      storage,
      offline: null,
      recommendations: null,
      audioElement: mockAudio
    });

    assert.equal(fakeAudioSession.type, 'playback');
    assert.ok(registeredActions.includes('previoustrack'));
    assert.ok(registeredActions.includes('nexttrack'));
    assert.equal(registeredActions.includes('seekbackward'), false);
    assert.equal(registeredActions.includes('seekforward'), false);

    const t1 = { id: 'dQw4w9WgXcQ', title: 'Track 1', artist: 'Artist', durationSeconds: 180 };
    const t2 = { id: 'trackNext002', title: 'Track 2', artist: 'Artist', durationSeconds: 200 };
    await player.playTrack(t1, [t1, t2]);
    assert.equal(mockAudio.src, 'https://cdn.example/c1.m4a');
    assert.ok(player._silentWavUrl.startsWith('blob:'));
    assert.ok(prefetchCalls.includes('trackNext002'));

    // First audio error advances to second candidate of gw1
    await mockAudio.emit('error');
    assert.equal(mockAudio.src, 'https://cdn.example/c2.m4a');

    // Second audio error excludes gw1 and loads gw2 cleanly on <audio>
    await mockAudio.emit('error');
    assert.equal(mockAudio.src, 'https://inv.example/backup.m4a');
    assert.equal(player.getSnapshot().engine, 'audio');
    assert.equal(player.getSnapshot().sourceType, 'invidious');
    assert.deepEqual(calls[1], ['gw1']);

    // Track ends on Lock Screen -> switches immediately using prefetched streamCache without refetching
    const countBeforeEnd = prefetchCalls.length;
    await mockAudio.emit('ended');
    assert.equal(player.currentTrack.id, 'trackNext002');
    assert.equal(mockAudio.src, 'https://cdn.example/next.m4a');
    assert.equal(prefetchCalls.length, countBeforeEnd);
  } finally {
    if (origNavDescriptor) {
      Object.defineProperty(globalThis, 'navigator', origNavDescriptor);
    }
  }
});

test('SonoraStorage supports SWR home cache, fast nodes, search item deletion, and playlist sort/reorder', async () => {
  const storage = new SonoraStorage();
  await storage.init();

  await storage.saveCachedHomeMood('ALL', [
    { id: 'dQw4w9WgXcQ', title: 'Track A', artist: 'Artist Z', durationSeconds: 210 },
    { id: '1N8hOpMqvYs', title: 'Track B', artist: 'Artist A', durationSeconds: 120 }
  ]);
  const cached = storage.getCachedHomeMood('ALL');
  assert.equal(cached?.tracks?.length, 2);
  assert.ok(cached.updatedAt > 0);

  await storage.saveFastNode('piped', 'https://fast-piped.example.com/');
  assert.equal(storage.fastNodes.piped, 'https://fast-piped.example.com');

  await storage.recordSearchQuery('Chill Mix');
  await storage.recordSearchQuery('Synthwave');
  await storage.removeSearchHistoryItem('chill mix');
  assert.deepEqual(storage.library.searchHistory, ['Synthwave']);

  const pl = await storage.createPlaylist('Sort Test', '', [
    { id: 'trk00000001', title: 'Beta', artist: 'Zed', durationSeconds: 300 },
    { id: 'trk00000002', title: 'Alpha', artist: 'Amy', durationSeconds: 150 },
    { id: 'trk00000003', title: 'Gamma', artist: 'Mid', durationSeconds: 220 }
  ]);

  assert.equal(await storage.sortPlaylistTracks(pl.id, 'TITLE'), true);
  assert.deepEqual(
    storage.library.playlists[0].tracks.map((t) => t.title),
    ['Alpha', 'Beta', 'Gamma']
  );

  assert.equal(await storage.sortPlaylistTracks(pl.id, 'DURATION'), true);
  assert.deepEqual(
    storage.library.playlists[0].tracks.map((t) => t.durationSeconds),
    [150, 220, 300]
  );

  assert.equal(await storage.moveTrackInPlaylist(pl.id, 2, 0), true);
  assert.equal(storage.library.playlists[0].tracks[0].title, 'Beta');
});

test('SonoraApi coalesces concurrent streams, parses lyrics queries, falls back to Invidious channels, and resolves offline CORS candidates', async () => {
  const parsedDash = parseLyricsTrackQuery('Kavinsky - Nightcall (Official Audio) [HD]', 'Kavinsky - Topic');
  assert.equal(parsedDash.artist, 'Kavinsky');
  assert.equal(parsedDash.title, 'Nightcall');

  const originalFetch = globalThis.fetch;
  let streamHits = 0;
  try {
    globalThis.fetch = async (url) => {
      const s = String(url);
      if (s.startsWith('https://priority-piped.example.com/streams/dQw4w9WgXcQ')) {
        streamHits++;
        await new Promise((r) => setTimeout(r, 25));
        return new Response(
          JSON.stringify({
            title: 'Song',
            uploader: 'Artist',
            duration: 180,
            audioStreams: [
              { url: 'https://rr1.googlevideo.com/audio.m4a', bitrate: 128000, mimeType: 'audio/mp4', codec: 'mp4a.40.2' }
            ]
          }),
          { status: 200 }
        );
      }
      if (s.startsWith('https://invidious.nerdvpn.de/api/v1/channels/UCtest123')) {
        return new Response(
          JSON.stringify({
            author: 'Fallback Artist',
            subCount: 150000,
            authorThumbnails: [{ url: 'https://yt3.googleusercontent.com/avatar.jpg' }],
            latestVideos: [{ videoId: '1N8hOpMqvYs', title: 'Channel Hit', author: 'Fallback Artist', lengthSeconds: 195 }]
          }),
          { status: 200 }
        );
      }
      if (s.startsWith('https://invidious.nerdvpn.de/api/v1/videos/dQw4w9WgXcQ')) {
        return new Response(
          JSON.stringify({
            adaptiveFormats: [{ url: 'https://rr5.googlevideo.com/raw.m4a', type: 'audio/mp4', bitrate: '128000' }]
          }),
          { status: 200 }
        );
      }
      return new Response('err', { status: 502 });
    };

    const api = new SonoraApi(() => ({
      fastNodes: { piped: 'https://priority-piped.example.com' }
    }));

    // Concurrent calls for the same stream should coalesce into a single fetch
    const [r1, r2] = await Promise.all([
      api.getStreamInfo('dQw4w9WgXcQ', 'HIGH'),
      api.getStreamInfo('dQw4w9WgXcQ', 'HIGH')
    ]);
    assert.equal(streamHits, 1);
    assert.equal(r1.streamUrl, r2.streamUrl);

    // Artist page falls back cleanly to Invidious /api/v1/channels/ when Piped fails
    const artist = await api.getArtistDetails({
      id: '/channel/UCtest123',
      channelUrl: '/channel/UCtest123',
      title: 'Fallback Artist',
      artist: ''
    });
    assert.equal(artist.tracks.length, 1);
    assert.equal(artist.tracks[0].id, '1N8hOpMqvYs');

    // Offline candidates elevate Invidious local=true CORS-safe route over raw googlevideo
    const offlineCandidates = await api.getOfflineStreamCandidates('dQw4w9WgXcQ', 'HIGH', [
      'https://rr1.googlevideo.com/audio.m4a'
    ]);
    assert.ok(offlineCandidates.some((u) => u.includes('local=true')));
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('SonoraPlayer keeps deterministic shuffle prefetch and supports queue reordering/removal/clear', async () => {
  const { SonoraPlayer } = await import('../src/player.js');
  const storage = new SonoraStorage();
  await storage.init();

  const mockAudio = {
    src: '',
    paused: true,
    currentTime: 0,
    duration: 180,
    playbackRate: 1,
    volume: 1,
    muted: false,
    setAttribute() {},
    removeAttribute() {},
    addEventListener() {},
    async play() { this.paused = false; },
    pause() { this.paused = true; },
    load() {}
  };

  const fakeApi = {
    async getStreamInfo(id) {
      return {
        engine: 'audio',
        sourceType: 'piped',
        sourceKey: 'gw1',
        streamUrl: `https://cdn.example/${id}.m4a`,
        streamCandidates: [`https://cdn.example/${id}.m4a`],
        mimeType: 'audio/mp4'
      };
    },
    async fetchLyrics() {
      return { synced: [], plain: '', source: '' };
    }
  };

  const player = new SonoraPlayer({
    api: fakeApi,
    storage,
    offline: null,
    recommendations: null,
    audioElement: mockAudio
  });

  const tracks = [
    { id: 't0000000001', title: 'Track 1', artist: 'A', durationSeconds: 180 },
    { id: 't0000000002', title: 'Track 2', artist: 'A', durationSeconds: 180 },
    { id: 't0000000003', title: 'Track 3', artist: 'A', durationSeconds: 180 }
  ];

  player.shuffleEnabled = true;
  await player.playTrack(tracks[0], tracks);
  const predictedNext = player.getUpcomingTrack();
  assert.ok(predictedNext && predictedNext.id !== tracks[0].id);

  await player.next(true);
  assert.equal(player.currentTrack.id, predictedNext.id);

  // Move and remove queue items
  player.shuffleEnabled = false;
  await player.playTrack(tracks[0], tracks);
  await player.moveQueueTrack(2, 1);
  assert.equal(player.queue[1].id, 't0000000003');
  await player.removeFromQueue(1);
  assert.equal(player.queue.length, 2);

  await player.clearQueue();
  assert.equal(player.queue.length, 0);
  assert.equal(player.currentIndex, -1);
});

test('SonoraOfflineManager reuses cached ObjectURLs across repeated playback lookups', async () => {
  const storage = new SonoraStorage();
  await storage.init();
  const mgr = new SonoraOfflineManager(storage);

  const origCaches = globalThis.caches;
  const origCreateObjectURL = URL.createObjectURL;
  let blobReads = 0;
  let urlCreates = 0;

  try {
    globalThis.caches = {
      async open() {
        return {
          async match() {
            blobReads++;
            return {
              async blob() {
                return new Blob([new Uint8Array(2048)], { type: 'audio/mp4' });
              }
            };
          }
        };
      }
    };
    URL.createObjectURL = () => {
      urlCreates++;
      return `blob:offline-${urlCreates}`;
    };

    const u1 = await mgr.getOfflinePlaybackUrl('dQw4w9WgXcQ');
    const u2 = await mgr.getOfflinePlaybackUrl('dQw4w9WgXcQ');
    assert.equal(u1, 'blob:offline-1');
    assert.equal(u2, 'blob:offline-1');
    assert.equal(blobReads, 1);
    assert.equal(urlCreates, 1);
  } finally {
    globalThis.caches = origCaches;
    URL.createObjectURL = origCreateObjectURL;
  }
});

test('SonoraStorage deduplicates playlists, computes listening stats with moodTags/tempoBpm, and supports password auth + non-destructive logout', async () => {
  const storage = new SonoraStorage();
  await storage.init();

  const pl = await storage.createPlaylist('Dupes', '', [
    { id: 'dQw4w9WgXcQ', title: 'Track 1', artist: 'Artist A', durationSeconds: 200 },
    { id: '1N8hOpMqvYs', title: 'Track 2', artist: 'Artist B', durationSeconds: 180 },
    { id: 'dQw4w9WgXcQ', title: 'Track 1 Duplicate', artist: 'Artist A', durationSeconds: 200 }
  ]);
  assert.equal(storage.library.playlists[0].tracks.length, 2);
  storage.library.playlists[0].tracks.push({
    id: 'dQw4w9WgXcQ',
    title: 'Track 1 Legacy Duplicate',
    artist: 'Artist A',
    durationSeconds: 200
  });
  const removed = await storage.deduplicatePlaylistTracks(pl.id);
  assert.equal(removed, 1);
  assert.equal(storage.library.playlists[0].tracks.length, 2);

  await storage.toggleFavorite({
    id: 'dQw4w9WgXcQ',
    title: 'Track 1',
    artist: 'Artist A',
    durationSeconds: 200,
    moodTags: ['весёлое', 'драйв'],
    tempoBpm: 128
  });
  await storage.recordTrackPlayStart({
    id: '1N8hOpMqvYs',
    title: 'Track 2',
    artist: 'Artist A',
    genre: 'Synthwave',
    moodTags: ['ночь', 'фокус'],
    tempoBpm: 112,
    durationSeconds: 180
  });
  const stats = storage.getListeningStats();
  assert.equal(stats.favoritesCount, 1);
  assert.equal(stats.historyCount, 1);
  assert.equal(stats.playlistsCount, 1);
  assert.equal(stats.topArtists[0], 'Artist A');
  assert.deepEqual(storage.trackStats['1N8hOpMqvYs'].moodTags, ['ночь', 'фокус']);
  assert.equal(storage.trackStats['1N8hOpMqvYs'].tempoBpm, 112);

  const created = await storage.registerAccount({
    name: 'Алексей',
    identifier: 'alex@example.com',
    password: 'StrongPassword1'
  });
  assert.equal(created.authType, 'password');
  assert.ok(created.passwordHash && created.passwordSalt);
  assert.equal(storage.activeAccount.id, created.id);

  await assert.rejects(() =>
    storage.registerAccount({ name: 'Dup', identifier: 'alex@example.com', password: 'AnotherPassword' })
  );

  await storage.logoutSession();
  assert.equal(storage.activeAccount, null);
  assert.equal(storage.accounts.length, 1);
  assert.equal(storage.library.favorites.length, 1);

  await assert.rejects(() =>
    storage.loginWithPassword({ identifier: 'alex@example.com', password: 'WrongPassword' })
  );

  const loggedIn = await storage.loginWithPassword({
    identifier: 'alex@example.com',
    password: 'StrongPassword1'
  });
  assert.equal(loggedIn.id, created.id);
  assert.equal(storage.activeAccount.email, 'alex@example.com');
});

test('SonoraApi resolves AUTO quality and paginates Piped playlists across nextpage tokens', async () => {
  assert.equal(resolveEffectiveQuality('HIGH'), 'HIGH');
  assert.ok(['LOW', 'MEDIUM', 'HIGH'].includes(resolveEffectiveQuality('AUTO')));

  const originalFetch = globalThis.fetch;
  try {
    globalThis.fetch = async (url) => {
      const s = String(url);
      if (s.startsWith('https://fast-pl.example.com/playlists/PLmulti123')) {
        return new Response(
          JSON.stringify({
            name: 'Big Mix',
            uploader: 'Curator',
            nextpage: 'page_2_token',
            relatedStreams: [
              { url: '/watch?v=dQw4w9WgXcQ', title: 'Track 1', uploaderName: 'Artist 1', duration: 180 }
            ]
          }),
          { status: 200 }
        );
      }
      if (s.startsWith('https://fast-pl.example.com/nextpage/playlists/PLmulti123')) {
        return new Response(
          JSON.stringify({
            nextpage: null,
            relatedStreams: [
              { url: '/watch?v=1N8hOpMqvYs', title: 'Track 2', uploaderName: 'Artist 2', duration: 210 }
            ]
          }),
          { status: 200 }
        );
      }
      return new Response('err', { status: 502 });
    };

    const api = new SonoraApi(() => ({
      fastNodes: { piped: 'https://fast-pl.example.com' }
    }));
    const pl = await api.getPlaylist('PLmulti123');
    assert.equal(pl.tracks.length, 2);
    assert.equal(pl.tracks[0].id, 'dQw4w9WgXcQ');
    assert.equal(pl.tracks[1].id, '1N8hOpMqvYs');
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('parseTrackVersionInfo, groupTrackVersions, and diversifyRecommendations link variants and prevent consecutive repeats', () => {
  const orig = parseTrackVersionInfo('Blinding Lights (Official Audio)', 'The Weeknd');
  const remix = parseTrackVersionInfo('Blinding Lights (Chromatics Remix)', 'The Weeknd');
  const live = parseTrackVersionInfo('Blinding Lights (Live at Wembley)', 'The Weeknd');
  const slowed = parseTrackVersionInfo('Blinding Lights (Slowed + Reverb)', 'The Weeknd');
  const cover = parseTrackVersionInfo('Blinding Lights (Acoustic Cover)', 'Another Singer');

  assert.equal(orig.versionType, 'original');
  assert.equal(remix.versionType, 'remix');
  assert.equal(live.versionType, 'live');
  assert.equal(slowed.versionType, 'slowed');
  assert.equal(cover.versionType, 'cover');
  assert.equal(orig.canonicalKey, remix.canonicalKey);
  assert.equal(orig.canonicalKey, live.canonicalKey);
  assert.equal(orig.canonicalKey, slowed.canonicalKey);

  const pool = [
    { id: 'v_orig00001', title: 'Blinding Lights', artist: 'The Weeknd', durationSeconds: 200 },
    { id: 'v_remix0002', title: 'Blinding Lights (Club Remix)', artist: 'The Weeknd', durationSeconds: 215 },
    { id: 'v_live00003', title: 'Blinding Lights (Live)', artist: 'The Weeknd', durationSeconds: 230 },
    { id: 'v_slow00004', title: 'Blinding Lights (Slowed + Reverb)', artist: 'The Weeknd', durationSeconds: 245 },
    { id: 'other000005', title: 'Nightcall', artist: 'Kavinsky', durationSeconds: 258 },
    { id: 'other000006', title: 'Midnight City', artist: 'M83', durationSeconds: 243 }
  ];

  const grouped = groupTrackVersions(pool[1], pool);
  assert.equal(grouped.originals.length, 1);
  assert.equal(grouped.remixes.length, 1);
  assert.equal(grouped.live.length, 1);
  assert.equal(grouped.other.length, 1);

  const diversified = diversifyRecommendations(pool);
  assert.equal(diversified[0].id, 'v_orig00001');
  assert.notEqual(diversified[1].canonicalKey, diversified[0].canonicalKey);
  for (let i = 1; i < diversified.length; i++) {
    const prev = diversified[i - 1];
    const cur = diversified[i];
    if (prev.id !== cur.id && i <= 3) {
      assert.notEqual(prev.artist, cur.artist);
    }
  }
});

test('SmartRecommendationEngine computes co-occurrence "Others Also Like" and "Similar to Favorites"', async () => {
  const storage = new SonoraStorage();
  await storage.init();

  const fav = {
    id: 'fav00000001',
    title: 'Nightcall',
    artist: 'Kavinsky',
    genre: 'Synthwave',
    year: 2010,
    tempoBpm: 92,
    durationSeconds: 258
  };
  const coLiked = {
    id: 'co000000002',
    title: 'A Real Hero',
    artist: 'College',
    genre: 'Synthwave',
    year: 2011,
    tempoBpm: 95,
    durationSeconds: 267
  };
  const simTrack = {
    id: 'sim00000003',
    title: 'Midnight Drive Synth',
    artist: 'Timecop1983',
    genre: 'Synthwave',
    year: 2018,
    tempoBpm: 96,
    durationSeconds: 240
  };
  const unrelated = {
    id: 'unr00000004',
    title: 'Hardstyle Gym Bass',
    artist: 'Zyzz',
    genre: 'Hardstyle',
    year: 2024,
    tempoBpm: 155,
    durationSeconds: 140
  };

  await storage.toggleFavorite(fav);
  await storage.createPlaylist('Synth Mix 1', '', [fav, coLiked]);
  await storage.createPlaylist('Synth Mix 2', '', [fav, coLiked, simTrack]);

  const engine = new SmartRecommendationEngine({ api: null, storage });
  const mixes = engine.buildPersonalizedMixes([fav, coLiked, simTrack, unrelated]);

  assert.ok(mixes.similarToFavorites.length >= 1);
  assert.ok(mixes.similarToFavorites.some((t) => t.id === coLiked.id || t.id === simTrack.id));
  assert.ok(mixes.alsoLikedTracks.length >= 1);
  assert.equal(mixes.alsoLikedTracks[0].id, coLiked.id);
});

test('SonoraPlayer enforces anti-cheat listening stats across pause, seek, reload, and stops on broken track with Retry', async () => {
  const { SonoraPlayer } = await import('../src/player.js');
  const storage = new SonoraStorage();
  await storage.init();

  assert.equal(getTimeOfDayBucket(new Date(2026, 0, 1, 8, 0).getTime()), 'morning');
  assert.equal(getTimeOfDayBucket(new Date(2026, 0, 1, 14, 0).getTime()), 'day');
  assert.equal(getTimeOfDayBucket(new Date(2026, 0, 1, 20, 0).getTime()), 'evening');
  assert.equal(getTimeOfDayBucket(new Date(2026, 0, 1, 2, 0).getTime()), 'night');

  const listeners = new Map();
  const mockAudio = {
    src: '',
    paused: true,
    currentTime: 0,
    duration: 200,
    playbackRate: 1,
    volume: 1,
    muted: false,
    setAttribute() {},
    removeAttribute() {},
    addEventListener(type, fn) {
      if (!listeners.has(type)) listeners.set(type, []);
      listeners.get(type).push(fn);
    },
    async emit(type) {
      for (const fn of listeners.get(type) || []) {
        await fn();
      }
    },
    async play() {
      this.paused = false;
      await this.emit('play');
    },
    pause() {
      this.paused = true;
    },
    load() {}
  };

  const errors = [];
  const fakeApi = {
    async getStreamInfo(id) {
      if (id === 'dead0000002') {
        throw new Error('502 Bad Gateway');
      }
      return {
        engine: 'audio',
        sourceType: 'piped',
        sourceKey: 'gw1',
        streamUrl: `https://cdn.example/${id}.m4a`,
        streamCandidates: [`https://cdn.example/${id}.m4a`],
        mimeType: 'audio/mp4',
        album: 'Test Album',
        year: 2022,
        genre: 'Indie'
      };
    },
    async fetchLyrics() {
      return { synced: [], plain: '', source: '' };
    }
  };

  const player = new SonoraPlayer({
    api: fakeApi,
    storage,
    offline: null,
    recommendations: null,
    audioElement: mockAudio,
    onError: (msg) => errors.push(msg)
  });

  const t1 = { id: 'live0000001', title: 'Good Track', artist: 'Good Artist', durationSeconds: 200 };
  const tDead = { id: 'dead0000002', title: 'Broken Track', artist: 'Broken Artist', durationSeconds: 180 };
  const t3 = { id: 'live0000003', title: 'Third Track', artist: 'Third Artist', durationSeconds: 210 };

  await player.playTrack(t1, [t1, tDead, t3]);
  assert.equal(storage.trackStats[t1.id].playCount, 1);

  // Pause & resume should NOT double-increment playCount
  await player.togglePlayPause(false);
  await player.togglePlayPause(true);
  assert.equal(storage.trackStats[t1.id].playCount, 1);

  // Seek forward to 190s without actual elapsed playback -> quick-skip/incomplete instead of cheating full duration
  player.seekTo(190);
  assert.equal(player._activeSession.seeked, true);

  // Moving to broken tDead stops on tDead and exposes playbackError instead of jumping to t3
  await player.next(false);
  assert.equal(player.currentTrack.id, tDead.id);
  assert.equal(player.isPlaying, false);
  assert.ok(player.getSnapshot().playbackError.length > 0);
  assert.ok(errors.some((m) => m.includes('502') || m.includes('Шлюз') || m.includes('Повторить') || m.includes('Не удалось')));

  // User manually advances to t3
  await player.next(false);
  assert.equal(player.currentTrack.id, t3.id);
  assert.equal(player.getSnapshot().playbackError, '');
  assert.equal(storage.trackStats[t3.id].playCount, 1);

  // Simulate genuine listen (>= 35s) and completion
  player._activeSession.listenedMs = 150000;
  await mockAudio.emit('ended');
  assert.equal(storage.trackStats[t3.id].completeCount, 1);
  const fullStats = storage.getListeningStats();
  assert.ok(fullStats.totalPlays >= 2);
  assert.ok(fullStats.totalListenedMinutes >= 2);
});

test('buildSafeAudioFilename, SonoraOfflineManager partial cache cleanup, and formatUserErrorRu work properly', async () => {
  assert.equal(
    buildSafeAudioFilename({ title: 'Song: One?', artist: 'Artist / Two' }, 'audio/mp4'),
    'Artist Two - Song One .m4a'.replace(' .m4a', '.m4a') // cleanPart collapses spaces and strips ?
  );
  assert.equal(
    buildSafeAudioFilename({ title: 'Track*', artist: 'Artist' }, 'audio/mpeg'),
    'Artist - Track.mp3'
  );
  assert.equal(
    formatUserErrorRu(new Error('Failed to fetch'), 'Ошибка'),
    'Не удалось подключиться к сети. Проверьте интернет или источники в Настройках.'
  );

  const storage = new SonoraStorage();
  await storage.init();
  const mgr = new SonoraOfflineManager(storage);

  const origCaches = globalThis.caches;
  const origFetch = globalThis.fetch;
  const deletedKeys = [];

  try {
    globalThis.caches = {
      async open() {
        return {
          async delete(k) {
            deletedKeys.push(k);
          }
        };
      }
    };
    globalThis.fetch = async () =>
      new Response(new Uint8Array(100), {
        status: 200,
        headers: { 'content-type': 'audio/mp4', 'content-length': '100' }
      });

    await assert.rejects(() =>
      mgr.downloadTrack({ id: 'dQw4w9WgXcQ', title: 'Tiny', artist: 'A' }, 'https://cdn.example/tiny.m4a')
    );
    assert.ok(deletedKeys.some((k) => k.includes('dQw4w9WgXcQ')));
  } finally {
    globalThis.caches = origCaches;
    globalThis.fetch = origFetch;
  }
});

test('extractChannelQuery & SonoraApi.resolveYouTubeChannelAccount resolve YouTube channel login cleanly', async () => {
  const qHandle = extractChannelQuery('@LofiGirl');
  assert.equal(qHandle?.kind, 'handle');
  assert.equal(qHandle?.pipedPath, '/@LofiGirl');

  const qUrl = extractChannelQuery('https://www.youtube.com/@SonoraMusic/playlists');
  assert.equal(qUrl?.kind, 'handle');
  assert.equal(qUrl?.handle, '@SonoraMusic');

  const qCid = extractChannelQuery('https://music.youtube.com/channel/UC1234567890123456789012');
  assert.equal(qCid?.kind, 'channelId');
  assert.equal(qCid?.channelId, 'UC1234567890123456789012');

  const qPl = extractChannelQuery('https://music.youtube.com/playlist?list=PLabcdef12345');
  assert.equal(qPl?.kind, 'playlistId');
  assert.equal(qPl?.playlistId, 'PLabcdef12345');

  const originalFetch = globalThis.fetch;
  try {
    globalThis.fetch = async (url) => {
      const s = String(url);
      if (s.startsWith('https://fast-ch.example.com/@SonoraMusic')) {
        return new Response(
          JSON.stringify({
            id: 'UC1234567890123456789012',
            name: 'Sonora Official',
            avatarUrl: 'https://yt3.ggpht.com/avatar.jpg',
            relatedStreams: [
              { url: '/watch?v=dQw4w9WgXcQ', title: 'Channel Track', uploaderName: 'Sonora Official', duration: 205 }
            ]
          }),
          { status: 200 }
        );
      }
      return new Response('err', { status: 404 });
    };

    const api = new SonoraApi(() => ({ fastNodes: { piped: 'https://fast-ch.example.com' } }));
    const res = await api.resolveYouTubeChannelAccount('https://youtube.com/@SonoraMusic');
    assert.equal(res.account.authType, 'youtube_channel');
    assert.equal(res.account.name, 'Sonora Official');
    assert.equal(res.account.handle, '@SonoraMusic');
    assert.equal(res.account.channelUrl, '/channel/UC1234567890123456789012');
    assert.equal(res.tracks.length, 1);
    assert.equal(res.playlists.length, 1);
    assert.equal(res.playlists[0].tracks[0].id, 'dQw4w9WgXcQ');
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('buildAccountAuthModalHtml renders Login, Register, and YouTube tabs without OAuth/Client ID clutter', async () => {
  const loginHtml = buildAccountAuthModalHtml({ activeAccount: null, accounts: [], tab: 'login' });
  assert.ok(loginHtml.includes('Вход в аккаунт'));
  assert.ok(loginHtml.includes('account-login-form'));
  assert.ok(!loginHtml.includes('Client ID'));
  assert.ok(!loginHtml.includes('Bookmarklet'));
  assert.ok(!loginHtml.includes('скрипт для консоли'));
  assert.ok(!loginHtml.includes('Takeout'));

  const regHtml = buildAccountAuthModalHtml({ activeAccount: null, accounts: [], tab: 'register' });
  assert.ok(regHtml.includes('account-register-form'));
  assert.ok(regHtml.includes('reg-password-confirm'));

  const ytOfflineHtml = buildAccountAuthModalHtml({ activeAccount: null, accounts: [], tab: 'youtube', isOnline: false });
  assert.ok(ytOfflineHtml.includes('account-youtube-form'));
  assert.ok(ytOfflineHtml.includes('Требуется подключение к интернету'));

  const storage = new SonoraStorage();
  await storage.init();
  await storage.upsertAccount({
    id: 'yt_UC123',
    name: 'My YT Channel',
    handle: '@mychannel',
    channelUrl: '/channel/UC123',
    authType: 'youtube_channel'
  });
  await storage.registerAccount({
    name: 'Алексей',
    identifier: 'alex@example.com',
    password: 'Password123'
  });

  const signedInHtml = buildAccountAuthModalHtml({
    activeAccount: storage.activeAccount,
    accounts: storage.accounts
  });
  assert.ok(signedInHtml.includes('account-profile-card'));
  assert.ok(signedInHtml.includes('Алексей'));
  assert.ok(signedInHtml.includes('Выйти из аккаунта'));

  await storage.switchAccount('yt_UC123');
  assert.equal(storage.activeAccount.channelUrl, '/channel/UC123');
  await storage.removeAccount('yt_UC123');
  assert.equal(storage.activeAccount.email, 'alex@example.com');
});

test('SonoraPlayer prevents 2-3s track-skipping loops on NotAllowedError, AbortError, and repeated early stream failures', async () => {
  const { SonoraPlayer } = await import('../src/player.js');
  const storage = new SonoraStorage();
  await storage.init();

  const listeners = new Map();
  let playBehavior = 'normal';
  const mockAudio = {
    src: '',
    paused: true,
    currentTime: 0,
    duration: 180,
    playbackRate: 1,
    volume: 1,
    muted: false,
    setAttribute() {},
    removeAttribute() {},
    addEventListener(type, fn) {
      if (!listeners.has(type)) listeners.set(type, []);
      listeners.get(type).push(fn);
    },
    async emit(type) {
      for (const fn of listeners.get(type) || []) {
        await fn();
      }
    },
    async play() {
      if (playBehavior === 'NotAllowedError') {
        const err = new Error('Autoplay blocked');
        err.name = 'NotAllowedError';
        throw err;
      }
      if (playBehavior === 'AbortError') {
        const err = new Error('Interrupted');
        err.name = 'AbortError';
        throw err;
      }
      this.paused = false;
      await this.emit('play');
      await this.emit('canplay');
    },
    pause() {
      this.paused = true;
    },
    load() {}
  };

  const fakeApi = {
    async getStreamInfo(id) {
      return {
        engine: 'audio',
        sourceType: 'piped',
        sourceKey: 'gw1',
        streamUrl: `https://cdn.example/${id}.m4a`,
        streamCandidates: [`https://cdn.example/${id}.m4a`],
        mimeType: 'audio/mp4'
      };
    },
    async fetchLyrics() {
      return { synced: [], plain: '', source: '' };
    }
  };

  const errors = [];
  const player = new SonoraPlayer({
    api: fakeApi,
    storage,
    offline: null,
    recommendations: null,
    audioElement: mockAudio,
    onError: (msg) => errors.push(msg)
  });

  const tracks = [
    { id: 'aa000000001', title: 'One', artist: 'A', durationSeconds: 200 },
    { id: 'bb000000002', title: 'Two', artist: 'A', durationSeconds: 200 },
    { id: 'cc000000003', title: 'Three', artist: 'A', durationSeconds: 200 }
  ];

  // NotAllowedError should pause on current track instead of skipping
  playBehavior = 'NotAllowedError';
  await player.playTrack(tracks[0], tracks);
  assert.equal(player.currentTrack.id, tracks[0].id);
  assert.equal(player.isPlaying, false);

  // AbortError should stay on current track without error toast
  playBehavior = 'AbortError';
  await player.playTrack(tracks[0], tracks);
  assert.equal(player.currentTrack.id, tracks[0].id);

  // Early stream failures at ~2s when retries are exhausted must stay on tracks[0] with playbackError
  // instead of jumping to tracks[1]
  playBehavior = 'normal';
  await player.playTrack(tracks[0], tracks);
  player.currentTime = 2;
  player.extractorRetries = player.maxExtractorRetries; // simulate exhausted gateways
  await mockAudio.emit('error');
  assert.equal(player.currentTrack.id, tracks[0].id);
  assert.equal(player.isPlaying, false);
  assert.ok(player.getSnapshot().playbackError.length > 0);
  assert.ok(errors.length >= 1);
});

test('SonoraPlayer recovers from 2-3s truncated ended streams and iterative NotSupportedError candidate failures without skipping tracks', async () => {
  const { SonoraPlayer } = await import('../src/player.js');
  const storage = new SonoraStorage();
  await storage.init();

  const listeners = new Map();
  const mockAudio = {
    src: '',
    paused: true,
    currentTime: 0,
    duration: 200,
    playbackRate: 1,
    volume: 1,
    muted: false,
    setAttribute() {},
    removeAttribute() {},
    addEventListener(type, fn) {
      if (!listeners.has(type)) listeners.set(type, []);
      listeners.get(type).push(fn);
    },
    async emit(type) {
      for (const fn of listeners.get(type) || []) {
        await fn();
      }
    },
    async play() {
      if (this.src.includes('bad-codec')) {
        const err = new Error('Unsupported codec');
        err.name = 'NotSupportedError';
        throw err;
      }
      this.paused = false;
      await this.emit('play');
      await this.emit('canplay');
    },
    pause() {
      this.paused = true;
    },
    load() {}
  };

  const reportedFailures = [];
  const api = new SonoraApi(() => ({
    fastNodes: { piped: 'https://broken-piped.example.com' }
  }));
  api.activeInstance = 'https://broken-piped.example.com';
  const origReport = api.reportStreamFailure.bind(api);
  api.reportStreamFailure = (gw) => {
    reportedFailures.push(gw);
    origReport(gw);
  };
  api.getStreamInfo = async (id, _q, { excludeGateways = new Set() } = {}) => {
    if (!excludeGateways.has('https://broken-piped.example.com')) {
      return {
        engine: 'audio',
        sourceType: 'piped',
        sourceKey: 'https://broken-piped.example.com',
        streamUrl: `https://broken-piped.example.com/${id}-c1.m4a`,
        streamCandidates: [
          `https://broken-piped.example.com/${id}-c1.m4a`,
          `https://broken-piped.example.com/${id}-bad-codec.webm`
        ],
        mimeType: 'audio/mp4'
      };
    }
    return {
      engine: 'audio',
      sourceType: 'invidious',
      sourceKey: 'https://healthy-inv.example.com',
      streamUrl: `https://healthy-inv.example.com/${id}-ok.m4a`,
      streamCandidates: [`https://healthy-inv.example.com/${id}-ok.m4a`],
      mimeType: 'audio/mp4'
    };
  };
  api.fetchLyrics = async () => ({ synced: [], plain: '', source: '' });

  const player = new SonoraPlayer({
    api,
    storage,
    offline: null,
    recommendations: null,
    audioElement: mockAudio
  });

  const t1 = { id: 'tr000000001', title: 'Track One', artist: 'A', durationSeconds: 200 };
  const t2 = { id: 'tr000000002', title: 'Track Two', artist: 'A', durationSeconds: 200 };

  await player.playTrack(t1, [t1, t2]);
  assert.equal(mockAudio.src, 'https://broken-piped.example.com/tr000000001-c1.m4a');

  // Stream truncates early at 2.4s even though duration=200s -> must NOT skip to t2!
  // Instead, it recovers through candidate #2 (which throws NotSupportedError and loops cleanly)
  // and rotates to the healthy Invidious gateway while clearing sticky broken node.
  mockAudio.currentTime = 2.4;
  await mockAudio.emit('ended');

  assert.equal(player.currentTrack.id, t1.id);
  assert.equal(mockAudio.src, 'https://healthy-inv.example.com/tr000000001-ok.m4a');
  assert.deepEqual(reportedFailures, ['https://broken-piped.example.com']);
  assert.equal(api.lastFastNodes.piped, '');
  assert.equal(api.activeInstance, null);
});

test('SonoraStorage offline sync queue deduplicates actions, tracks retries, and resolves playlist conflicts by timestamp/version', async () => {
  const storage = new SonoraStorage();
  await storage.init();

  const a1 = await storage.enqueueSyncAction({
    type: 'sync_yt_playlist',
    entityId: 'PL123',
    payload: { name: 'Mix v1' },
    version: 1,
    updatedAt: 1000
  });
  const a2 = await storage.enqueueSyncAction({
    type: 'sync_yt_playlist',
    entityId: 'PL123',
    payload: { name: 'Mix v2' },
    version: 2,
    updatedAt: 2000
  });
  assert.equal(a1.id, a2.id);
  assert.equal(storage.getPendingSyncCount(), 1);
  assert.equal(storage.syncQueue[0].payload.name, 'Mix v2');

  for (let i = 0; i < 5; i++) {
    await storage.failSyncAction(a1.id, 'Network down');
  }
  assert.equal(storage.syncQueue[0].status, 'failed');
  assert.equal(storage.getPendingSyncCount(), 0);
  await storage.completeSyncAction(a1.id);
  assert.equal(storage.syncQueue.length, 0);

  const localPl = {
    id: 42,
    name: 'Local Name',
    description: 'Local desc',
    youtubePlaylistId: 'PL123',
    tracks: [{ id: 'trk00000001', title: 'Local Song', artist: 'A', durationSeconds: 180 }],
    updatedAt: 1500,
    version: 2
  };
  const remotePl = {
    name: 'Remote Newer Name',
    description: 'Remote desc',
    youtubePlaylistId: 'PL123',
    tracks: [
      { id: 'trk00000001', title: 'Local Song', artist: 'A', durationSeconds: 180 },
      { id: 'trk00000002', title: 'Remote Song', artist: 'B', durationSeconds: 200 }
    ],
    updatedAt: 2500,
    version: 3
  };
  const merged = storage.resolvePlaylistConflict(localPl, remotePl);
  assert.equal(merged.name, 'Remote Newer Name');
  assert.equal(merged.tracks.length, 2);
  assert.equal(merged.version, 4);
});

test('SonoraPlayer blocks rapid track-switch races, restores listening session on reload without inflating playCount, and handles offline uncached tracks', async () => {
  const { SonoraPlayer } = await import('../src/player.js');
  const storage = new SonoraStorage();
  await storage.init();

  const t1 = { id: 'race0000001', title: 'Slow Track', artist: 'Artist 1', durationSeconds: 200 };
  const t2 = { id: 'race0000002', title: 'Fast Track', artist: 'Artist 2', durationSeconds: 210 };

  const listeners = new Map();
  const mockAudio = {
    src: '',
    paused: true,
    currentTime: 0,
    duration: 200,
    playbackRate: 1,
    volume: 1,
    muted: false,
    setAttribute() {},
    removeAttribute() {},
    addEventListener(type, fn) {
      if (!listeners.has(type)) listeners.set(type, []);
      listeners.get(type).push(fn);
    },
    async emit(type) {
      for (const fn of listeners.get(type) || []) {
        await fn();
      }
    },
    async play() {
      this.paused = false;
      await this.emit('play');
      await this.emit('canplay');
    },
    pause() {
      this.paused = true;
    },
    load() {}
  };

  let resolveSlowStream;
  const slowPromise = new Promise((r) => {
    resolveSlowStream = r;
  });
  const errors = [];
  const fakeApi = {
    async getStreamInfo(id) {
      if (id === t1.id) {
        await slowPromise;
      }
      return {
        engine: 'audio',
        sourceType: 'piped',
        sourceKey: 'gw1',
        streamUrl: `https://cdn.example/${id}.m4a`,
        streamCandidates: [`https://cdn.example/${id}.m4a`],
        mimeType: 'audio/mp4',
        album: 'Enriched Album',
        year: 2024,
        genre: 'Electronic'
      };
    },
    async fetchLyrics() {
      return { synced: [], plain: '', source: '' };
    }
  };

  const player = new SonoraPlayer({
    api: fakeApi,
    storage,
    offline: null,
    recommendations: null,
    audioElement: mockAudio,
    onError: (msg) => errors.push(msg)
  });

  // Start t1 (hangs on network), immediately switch to t2
  const p1 = player.playTrack(t1, [t1, t2]);
  await player.playTrack(t2, [t1, t2]);
  resolveSlowStream();
  await p1;

  // t1's delayed response must NOT overwrite t2
  assert.equal(player.currentTrack.id, t2.id);
  assert.equal(mockAudio.src, `https://cdn.example/${t2.id}.m4a`);
  assert.equal(storage.trackStats[t2.id].album, 'Enriched Album');
  assert.equal(storage.trackStats[t2.id].playCount, 1);

  // Simulate reload restoration with saved session state
  await player._persistPlayback(true);
  const reloadedPlayer = new SonoraPlayer({
    api: fakeApi,
    storage,
    offline: null,
    recommendations: null,
    audioElement: { ...mockAudio, src: '', paused: true, addEventListener() {} },
    onError: (msg) => errors.push(msg)
  });
  assert.equal(reloadedPlayer._activeSession?.track?.id, t2.id);
  assert.equal(reloadedPlayer._activeSession?.playCounted, true);
  await reloadedPlayer.togglePlayPause(true);
  // Resuming restored session does NOT double-increment playCount
  assert.equal(storage.trackStats[t2.id].playCount, 1);

  // Offline uncached track shows clear Russian offline error
  const origNav = Object.getOwnPropertyDescriptor(globalThis, 'navigator');
  try {
    Object.defineProperty(globalThis, 'navigator', {
      configurable: true,
      value: { onLine: false }
    });
    await player.playTrack({ id: 'uncached001', title: 'Uncached', artist: 'A', durationSeconds: 180 });
    assert.ok(errors.some((m) => m.includes('Нет подключения к интернету')));
  } finally {
    if (origNav) Object.defineProperty(globalThis, 'navigator', origNav);
    else delete globalThis.navigator;
  }
});

test('hashPasswordWithSalt/verifyPasswordHash and Service Worker SHELL_ASSETS integrity check pass', async () => {
  const hashed = await hashPasswordWithSalt('MySecret99');
  assert.equal(await verifyPasswordHash('MySecret99', hashed.saltB64, hashed.hashB64, hashed.iterations), true);
  assert.equal(await verifyPasswordHash('WrongPass99', hashed.saltB64, hashed.hashB64, hashed.iterations), false);

  const swText = await fs.readFile(path.resolve('ios-pwa/sw.js'), 'utf8');
  assert.ok(!swText.includes('youtube-oauth.js'));
  const matches = [...swText.matchAll(/'(\.\/[^']+)'/g)].map((m) => m[1]);
  assert.ok(matches.includes('./src/app.js'));
  for (const rel of matches) {
    if (rel === './') continue;
    const diskPath = path.resolve('ios-pwa', rel.slice(2));
    await fs.access(diskPath);
  }
});

test('SonoraOfflineManager rejects 3KB HTML/HLS stubs, cleans corrupt entries, and translates MediaErrors cleanly', async () => {
  assert.match(
    formatUserErrorRu(new Error('Failed to load because no supported source was found.')),
    /Формат аудио не поддерживается/
  );

  const storage = new SonoraStorage();
  await storage.init();
  const mgr = new SonoraOfflineManager(storage);

  const origCaches = globalThis.caches;
  const origFetch = globalThis.fetch;
  const origCreateObjectURL = URL.createObjectURL;
  const storeMap = new Map();

  try {
    globalThis.caches = {
      async open() {
        return {
          async put(key, resp) {
            storeMap.set(key, resp);
          },
          async match(key) {
            return storeMap.get(key) || null;
          },
          async delete(key) {
            return storeMap.delete(key);
          }
        };
      }
    };
    URL.createObjectURL = () => 'blob:mock-valid';

    globalThis.fetch = async (url) => {
      const s = String(url);
      if (s.includes('html-stub')) {
        return new Response('<html><body>Error 403</body></html>', {
          status: 200,
          headers: { 'content-type': 'text/html' }
        });
      }
      if (s.includes('fake-3kb-m4a')) {
        const bytes = new Uint8Array(3072);
        bytes.set(new TextEncoder().encode('#EXTM3U\n#EXT-X-VERSION:3\n'));
        return new Response(bytes, {
          status: 200,
          headers: { 'content-type': 'audio/mp4', 'content-length': '3072' }
        });
      }
      return new Response(new Uint8Array(32768), {
        status: 200,
        headers: { 'content-type': 'audio/mp4', 'content-length': '32768' }
      });
    };

    const track = { id: 'kzTrack1234', title: 'Ер жүрегі', artist: 'Бауыржан Нұрмұхан', durationSeconds: 149 };

    // Reject HLS URLs and 3KB HTML/M3U8 candidates, falling back to real 32KB audio candidate
    const savedBytes = await mgr.downloadTrackWithCandidates(track, [
      'https://cdn.example/playlist.m3u8',
      'https://cdn.example/html-stub',
      'https://cdn.example/fake-3kb-m4a',
      'https://cdn.example/valid-audio.m4a'
    ]);
    assert.equal(savedBytes, 32768);
    assert.equal(mgr.isDownloaded(track.id), true);

    // Simulate legacy corrupt 3KB entry left in storage + cache
    await storage.saveDownloadedTrack({
      ...track,
      id: 'legacy3kb99',
      sizeBytes: 3072,
      mimeType: 'audio/mp4',
      downloadedAt: Date.now()
    });
    storeMap.set(
      './offline-audio/legacy3kb99',
      new Response(new Uint8Array(3072), { status: 200, headers: { 'content-type': 'audio/mp4' } })
    );
    const cleanedCount = await mgr.cleanupCorruptTracks();
    assert.equal(cleanedCount, 1);
    assert.equal(mgr.isDownloaded('legacy3kb99'), false);
  } finally {
    globalThis.caches = origCaches;
    globalThis.fetch = origFetch;
    URL.createObjectURL = origCreateObjectURL;
  }
});

test('SonoraPlayer purges corrupt offline cache on NotSupportedError and falls back to online stream', async () => {
  const { SonoraPlayer } = await import('../src/player.js');
  const storage = new SonoraStorage();
  await storage.init();

  const track = { id: 'kzPlay12345', title: 'Ер жүрегі', artist: 'Бауыржан Нұрмұхан', durationSeconds: 149 };
  let offlineRemoved = false;
  let invalidatedId = '';
  const errors = [];

  const fakeOffline = {
    async getOfflinePlaybackUrl(id) {
      return id === track.id && !offlineRemoved ? 'blob:corrupt-3kb' : null;
    },
    async removeTrack(id) {
      if (id === track.id) offlineRemoved = true;
    }
  };

  const fakeApi = {
    async getStreamInfo(id) {
      return {
        engine: 'audio',
        sourceType: 'invidious',
        sourceKey: 'https://inv.example',
        id,
        title: track.title,
        artist: track.artist,
        durationSeconds: 149,
        streamUrl: 'https://inv.example/latest_version?id=kzPlay12345&itag=140&local=true',
        streamCandidates: ['https://inv.example/latest_version?id=kzPlay12345&itag=140&local=true']
      };
    },
    async fetchLyrics() {
      return { synced: [], plain: '', source: '' };
    },
    async getRelatedTracks() {
      return [];
    }
  };

  const mockAudio = {
    src: '',
    paused: true,
    currentTime: 0,
    duration: 149,
    playbackRate: 1,
    volume: 1,
    muted: false,
    setAttribute() {},
    removeAttribute() {},
    addEventListener() {},
    pause() {
      this.paused = true;
    },
    async play() {
      if (this.src === 'blob:corrupt-3kb') {
        const err = new Error('Failed to load because no supported source was found.');
        err.name = 'NotSupportedError';
        throw err;
      }
      this.paused = false;
    }
  };

  const player = new SonoraPlayer({
    api: fakeApi,
    storage,
    offline: fakeOffline,
    recommendations: null,
    audioElement: mockAudio,
    onError: (msg) => errors.push(msg),
    onOfflineInvalidated: (id) => {
      invalidatedId = id;
    }
  });

  await player.playTrack(track);
  assert.equal(offlineRemoved, true);
  assert.equal(invalidatedId, track.id);
  assert.equal(player.isOfflineSource, false);
  assert.equal(mockAudio.src, 'https://inv.example/latest_version?id=kzPlay12345&itag=140&local=true');
  assert.ok(!errors.some((m) => m.includes('Failed to load because no supported source')));
});

test('B-1 & B-2: sw.js uses concrete CACHE_VERSION/CACHE_REV and SHELL_ASSETS covers every src/*.js import', async () => {
  const swPath = path.resolve(import.meta.dirname, '../sw.js');
  const swText = await fs.readFile(swPath, 'utf8');
  assert.equal(swText.includes('__BUILD_VERSION__'), false);
  assert.match(swText, /const CACHE_VERSION = 'v\d+\.\d+\.\d+';/);
  assert.match(swText, /const CACHE_REV = '[^']+';/);

  const assetsMatch = swText.match(/const SHELL_ASSETS = \[([\s\S]*?)\];/);
  assert.ok(assetsMatch);
  const assets = Array.from(assetsMatch[1].matchAll(/'([^']+)'/g), (m) => m[1]);
  const assetSet = new Set(assets);

  const rootDir = path.resolve(import.meta.dirname, '..');
  for (const rel of assets) {
    const target = rel === './' ? path.join(rootDir, 'index.html') : path.join(rootDir, rel.replace(/^\.\//, ''));
    await fs.access(target);
  }

  const srcDir = path.join(rootDir, 'src');
  const srcFiles = (await fs.readdir(srcDir)).filter((name) => name.endsWith('.js'));
  for (const file of srcFiles) {
    const relModule = `./src/${file}`;
    assert.ok(assetSet.has(relModule), `Missing ${relModule} in sw.js SHELL_ASSETS`);
    const content = await fs.readFile(path.join(srcDir, file), 'utf8');
    const imports = Array.from(content.matchAll(/from\s+['"](\.\/[^'"]+)['"]/g), (m) => m[1]);
    for (const imp of imports) {
      const resolved = `./src/${imp.replace(/^\.\//, '')}`;
      assert.ok(assetSet.has(resolved), `Imported module ${resolved} (from ${file}) missing from SHELL_ASSETS`);
    }
  }
});

test('B-3: playlist names and IDs with HTML injection characters are escaped in modals and zero inline style= attrs exist', async () => {
  const maliciousPlaylist = {
    id: 'pl" onclick="alert(1)',
    name: '<script>alert("xss")</script> & Рок',
    description: '"><img src=x onerror=alert(1)>',
    tracks: [{ id: 'vid12345678', title: 'Track <b>1</b>', artist: 'Artist & Co' }]
  };
  const track = maliciousPlaylist.tracks[0];

  const htmlSamples = [
    buildRenamePlaylistModalHtml(maliciousPlaylist),
    buildDeletePlaylistModalHtml(maliciousPlaylist),
    buildAddToPlaylistModalHtml(track, [maliciousPlaylist]),
    buildAddTracksPickerModalHtml({
      playlistId: maliciousPlaylist.id,
      tab: 'favorites',
      query: '',
      results: [],
      loading: false,
      playlistTrackIds: new Set(['vid12345678']),
      favorites: [track],
      history: [],
      registerTrack: () => {},
      getSafeThumb: () => 'https://example.com/thumb.jpg'
    })
  ];

  for (const html of htmlSamples) {
    assert.equal(html.includes('<script>'), false);
    assert.equal(html.includes('<img src=x onerror='), false);
    assert.equal(html.includes('onclick="alert(1)"'), false);
    assert.ok(!/\sstyle=/.test(html), 'Modal HTML must not contain inline style= attributes for strict CSP');
  }
  assert.ok(htmlSamples[0].includes('&lt;script&gt;alert(&quot;xss&quot;)&lt;/script&gt; &amp; Рок'));

  const rootDir = path.resolve(import.meta.dirname, '..');
  const indexHtml = await fs.readFile(path.join(rootDir, 'index.html'), 'utf8');
  const appJs = await fs.readFile(path.join(rootDir, 'src/app.js'), 'utf8');
  const modalsJs = await fs.readFile(path.join(rootDir, 'src/modals.js'), 'utf8');
  assert.equal(/\sstyle="/.test(indexHtml), false);
  assert.equal(/\sstyle="/.test(appJs), false);
  assert.equal(/\sstyle="/.test(modalsJs), false);
});

test('B-4: normalizeBackupPayload and SonoraStorage.importBackupObject reject invalid files atomically without losing data', async () => {
  assert.throws(() => normalizeBackupPayload(null));
  assert.throws(() => normalizeBackupPayload([1, 2, 3]));
  assert.throws(() => normalizeBackupPayload({ hello: 'world' }));

  const storage = new SonoraStorage('sonora_atomic_test_' + Date.now());
  await storage.init();
  await storage.toggleFavorite({ id: 'keepFav00001', title: 'Keep Me', artist: 'Artist', durationSeconds: 180 });
  const created = await storage.createPlaylist('Мой плейлист', '');

  await assert.rejects(() => storage.importBackupObject({ unrelated: true }));
  await assert.rejects(() => storage.importBackupObject('not-an-object'));

  assert.equal(storage.library.favorites.length, 1);
  assert.equal(storage.library.favorites[0].id, 'keepFav00001');
  assert.equal(storage.library.playlists.length, 1);
  assert.equal(storage.library.playlists[0].id, created.id);
});

test('B-5 & F-2: QuotaExceededError message is localized and stale offline cache cleanup keeps pinned tracks', async () => {
  const quotaErr = Object.assign(new Error('Quota exceeded'), { name: 'QuotaExceededError' });
  const msg = formatUserErrorRu(quotaErr);
  assert.match(msg, /памяти|квота|Настройках/i);
  assert.equal(msg.includes('Лимит запросов'), false);

  const storage = new SonoraStorage('sonora_stale_test_' + Date.now());
  await storage.init();

  const favTrack = { id: 'favOld000001', title: 'Fav Old', artist: 'A', durationSeconds: 180 };
  const plTrack = { id: 'plOld0000002', title: 'Pl Old', artist: 'B', durationSeconds: 180 };
  const staleTrack = { id: 'staleOld0003', title: 'Stale Old', artist: 'C', durationSeconds: 180 };
  const freshTrack = { id: 'freshUnpin04', title: 'Fresh Unpin', artist: 'D', durationSeconds: 180 };

  await storage.toggleFavorite(favTrack);
  const pl = await storage.createPlaylist('Pinned', '');
  await storage.addTrackToPlaylist(pl.id, plTrack);

  const now = Date.UTC(2026, 10, 29);
  const fortyDaysAgo = now - 40 * 24 * 60 * 60 * 1000;
  const twoDaysAgo = now - 2 * 24 * 60 * 60 * 1000;

  await storage.saveDownloadedTrack({ ...favTrack, sizeBytes: 3_000_000, mimeType: 'audio/mp4', downloadedAt: fortyDaysAgo });
  await storage.saveDownloadedTrack({ ...plTrack, sizeBytes: 2_500_000, mimeType: 'audio/mp4', downloadedAt: fortyDaysAgo });
  await storage.saveDownloadedTrack({ ...staleTrack, sizeBytes: 4_000_000, mimeType: 'audio/mp4', downloadedAt: fortyDaysAgo });
  await storage.saveDownloadedTrack({ ...freshTrack, sizeBytes: 1_500_000, mimeType: 'audio/mp4', downloadedAt: twoDaysAgo });
  await storage.saveCachedHomeMood('ALL', [staleTrack]);

  const offline = new SonoraOfflineManager(storage);
  const beforeStats = await offline.getStaleCacheStats(30, now);
  assert.equal(beforeStats.staleTrackCount, 1);
  assert.ok(beforeStats.homeCacheBytes > 0);

  const removed = await offline.clearStaleCache({ maxAgeDays: 30, nowMs: now, includeHomeCache: true });
  assert.ok(removed >= 1);
  assert.equal(offline.isDownloaded(staleTrack.id), false);
  assert.equal(offline.isDownloaded(favTrack.id), true);
  assert.equal(offline.isDownloaded(plTrack.id), true);
  assert.equal(offline.isDownloaded(freshTrack.id), true);
  assert.equal(storage.getCachedHomeMood('ALL'), null);
});

test('B-6: SonoraPlayer shuffle visits every track in a cycle before repeating', () => {
  const storage = new SonoraStorage('sonora_shuffle_test_' + Date.now());
  const offline = new SonoraOfflineManager(storage);
  const player = new SonoraPlayer({
    api: {},
    storage,
    offline,
    audioElement: {
      src: '',
      paused: true,
      currentTime: 0,
      duration: 180,
      playbackRate: 1,
      volume: 1,
      muted: false,
      addEventListener() {},
      setAttribute() {},
      removeAttribute() {}
    }
  });

  const queue = [
    { id: 'trk000000001', title: 'T1', artist: 'A1', durationSeconds: 180 },
    { id: 'trk000000002', title: 'T2', artist: 'A2', durationSeconds: 180 },
    { id: 'trk000000003', title: 'T3', artist: 'A3', durationSeconds: 180 },
    { id: 'trk000000004', title: 'T4', artist: 'A4', durationSeconds: 180 }
  ];
  player.queue = queue;
  player.currentIndex = 0;
  player.shuffleEnabled = true;
  player.repeatMode = 'ALL';

  const visited = new Set([queue[player.currentIndex].id]);
  for (let i = 0; i < queue.length - 1; i++) {
    const nextIdx = player._computeNextShuffleIndex();
    assert.notEqual(nextIdx, -1);
    const id = queue[nextIdx].id;
    assert.equal(visited.has(id), false, `Repeated ${id} within first shuffle cycle`);
    visited.add(id);
    player.currentIndex = nextIdx;
  }
  assert.equal(visited.size, queue.length);
});

test('B-8: SonoraStorage survives SecurityError and corrupt localStorage JSON without throwing', async () => {
  const prevStorage = globalThis.localStorage;
  try {
    Object.defineProperty(globalThis, 'localStorage', {
      configurable: true,
      value: {
        getItem() {
          const err = new Error('Storage disabled');
          err.name = 'SecurityError';
          throw err;
        },
        setItem() {
          const err = new Error('Storage disabled');
          err.name = 'SecurityError';
          throw err;
        },
        removeItem() {}
      }
    });

    const restrictedStorage = new SonoraStorage();
    await restrictedStorage.init();
    assert.deepEqual(restrictedStorage.library.playlists, []);
    await restrictedStorage.createPlaylist('Volatile Session List', '');
    assert.equal(restrictedStorage.library.playlists.length, 1);
    assert.ok(restrictedStorage.memoryFallback.size > 0);

    Object.defineProperty(globalThis, 'localStorage', {
      configurable: true,
      value: {
        getItem() {
          return '{corrupt_json:::[';
        },
        setItem() {},
        removeItem() {}
      }
    });
    const corruptStorage = new SonoraStorage();
    await corruptStorage.init();
    assert.deepEqual(corruptStorage.library.favorites, []);
  } finally {
    if (prevStorage === undefined) {
      delete globalThis.localStorage;
    } else {
      Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: prevStorage });
    }
  }
});

test('B-9: diversifyRecommendations handles edge inputs and never places duplicate track IDs consecutively', () => {
  assert.deepEqual(diversifyRecommendations([]), []);
  const single = [{ id: 'single000001', title: 'Solo', artist: 'Soloist' }];
  assert.equal(diversifyRecommendations(single).length, 1);

  const dupHeavy = [
    { id: 'dupTrack0001', title: 'Same', artist: 'A' },
    { id: 'dupTrack0001', title: 'Same', artist: 'A' },
    { id: 'dupTrack0002', title: 'Other', artist: 'B' },
    { id: 'dupTrack0001', title: 'Same', artist: 'A' }
  ];
  const out = diversifyRecommendations(dupHeavy);
  for (let i = 1; i < out.length; i++) {
    assert.notEqual(out[i].id, out[i - 1].id);
  }
});

test('B-10 & B-11: manifest separates any/maskable icons with dark theme_color, apple-touch-icon is 180x180 opaque, and viewport permits zoom', async () => {
  const rootDir = path.resolve(import.meta.dirname, '..');
  const manifest = JSON.parse(await fs.readFile(path.join(rootDir, 'manifest.webmanifest'), 'utf8'));
  assert.equal(manifest.theme_color, '#000000');
  const purposes = manifest.icons.map((i) => i.purpose);
  assert.equal(purposes.some((p) => p.includes('any maskable')), false);
  assert.ok(purposes.includes('any'));
  assert.ok(purposes.includes('maskable'));

  const png = await fs.readFile(path.join(rootDir, 'icons/apple-touch-icon.png'));
  const width = png.readUInt32BE(16);
  const height = png.readUInt32BE(20);
  const colorType = png.readUInt8(25);
  assert.equal(width, 180);
  assert.equal(height, 180);
  assert.equal(colorType, 2, 'apple-touch-icon.png must be opaque RGB without alpha transparency');

  const indexHtml = await fs.readFile(path.join(rootDir, 'index.html'), 'utf8');
  assert.equal(indexHtml.includes('maximum-scale=1'), false);
  assert.equal(indexHtml.includes('user-scalable=no'), false);
});

test('N-1, N-2, N-3: hash navigation round-trips screens and reconciles stale playlist headers on tab change or deletion', () => {
  const hash = buildNavHash({
    activeTab: 'library',
    selectedPlaylistId: 42,
    playerExpanded: true
  });
  assert.equal(hash, '#tab=library&playlist=42&player=1');
  const parsed = parseNavHash(hash);
  assert.deepEqual(parsed, {
    activeTab: 'library',
    selectedPlaylistId: 42,
    playerExpanded: true
  });

  const staleState = {
    activeTab: 'library',
    librarySubtab: 'playlists',
    selectedPlaylistId: 999,
    playlistFilter: 'rock',
    playlistEditMode: true,
    searchFilter: 'TRACKS',
    selectedArtist: { title: 'Leftover' }
  };
  const infoMissingPl = reconcileNavigationState(staleState, [{ id: 1, name: 'Existing' }]);
  assert.equal(staleState.selectedPlaylistId, null);
  assert.equal(staleState.selectedArtist, null);
  assert.equal(staleState.playlistEditMode, false);
  assert.equal(infoMissingPl.title, 'Медиатека');
  assert.equal(infoMissingPl.backAction, null);

  const activeState = {
    activeTab: 'library',
    librarySubtab: 'playlists',
    selectedPlaylistId: 7,
    searchFilter: 'TRACKS',
    selectedArtist: null
  };
  const infoActivePl = reconcileNavigationState(activeState, [{ id: 7, name: 'Рок-подборка' }]);
  assert.equal(infoActivePl.title, 'Рок-подборка');
  assert.equal(infoActivePl.backAction, 'close-playlist');
});

test('V-2, V-4, V-5: CSS defines accessible font sizes (>=11px), reduced-motion-only !important, and >=4.5:1 WCAG contrast', async () => {
  const cssPath = path.resolve(import.meta.dirname, '../styles.css');
  const css = await fs.readFile(cssPath, 'utf8');

  const fontSizes = Array.from(css.matchAll(/font-size:\s*([0-9.]+)px/g), (m) => Number(m[1]));
  assert.ok(fontSizes.length > 0);
  for (const sz of fontSizes) {
    assert.ok(sz >= 11, `Found font-size ${sz}px below 11px minimum`);
  }

  const cssWithoutComments = css.replace(/\/\*[\s\S]*?\*\//g, '');
  const lines = cssWithoutComments.split('\n');
  lines.forEach((line, idx) => {
    if (line.includes('!important')) {
      const prevContext = lines.slice(Math.max(0, idx - 8), idx + 1).join('\n');
      assert.ok(
        prevContext.includes('prefers-reduced-motion'),
        `Unexpected !important outside prefers-reduced-motion on line ${idx + 1}`
      );
    }
  });

  const srgbToLin = (c) => {
    const v = c / 255;
    return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
  };
  const lum = ([r, g, b]) => 0.2126 * srgbToLin(r) + 0.7152 * srgbToLin(g) + 0.0722 * srgbToLin(b);
  const contrast = (fg, bg) => {
    const l1 = lum(fg);
    const l2 = lum(bg);
    return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
  };
  const parseCssColor = (val, over = [255, 255, 255]) => {
    const trimmed = val.trim();
    if (trimmed.startsWith('#')) {
      const hex = trimmed.slice(1);
      return [0, 2, 4].map((i) => parseInt(hex.slice(i, i + 2), 16));
    }
    const m = trimmed.match(/rgba?\(([^)]+)\)/);
    const parts = m[1].split(',').map((s) => Number(s.trim()));
    const a = parts.length > 3 ? parts[3] : 1;
    return [0, 1, 2].map((i) => a * parts[i] + (1 - a) * over[i]);
  };
  const extractVars = (block) => {
    const out = {};
    for (const m of block.matchAll(/(--[a-zA-Z0-9-]+)\s*:\s*([^;]+);/g)) {
      out[m[1]] = m[2].trim();
    }
    return out;
  };

  const lightVars = extractVars(css.match(/:root\s*\{([^}]+)\}/)[1]);
  const darkVars = extractVars(css.match(/html\[data-theme="dark"\]\s*\{([^}]+)\}/)[1]);

  for (const [label, vars, fallbackBg] of [
    ['light', lightVars, [255, 255, 255]],
    ['dark', darkVars, [0, 0, 0]]
  ]) {
    for (const bgKey of ['--bg', '--bg-elevated', '--bg-mini']) {
      const bg = parseCssColor(vars[bgKey], fallbackBg);
      for (const fgKey of ['--text', '--text-secondary', '--text-tertiary', '--accent', '--danger', '--warn']) {
        const fg = parseCssColor(vars[fgKey], bg);
        const ratio = contrast(fg, bg);
        assert.ok(ratio >= 4.5, `${label} ${fgKey} on ${bgKey} contrast ${ratio.toFixed(2)} < 4.5`);
      }
    }
    const accentBg = parseCssColor(vars['--accent'], fallbackBg);
    const accentFg = parseCssColor(vars['--accent-contrast'], accentBg);
    assert.ok(contrast(accentFg, accentBg) >= 4.5, `${label} --accent-contrast on --accent < 4.5`);
  }

  for (const playerBgHex of ['#1b2820', '#0d1210']) {
    const bg = parseCssColor(playerBgHex);
    for (const fgKey of ['--player-text', '--player-muted', '--player-lyric-inactive', '--player-accent']) {
      const fg = parseCssColor(lightVars[fgKey], bg);
      assert.ok(contrast(fg, bg) >= 4.5, `player ${fgKey} on ${playerBgHex} < 4.5`);
    }
  }
});

test('applyDocumentTheme synchronizes data-theme and meta[name="theme-color"] media attributes', () => {
  const createEl = (attrs = {}) => {
    const map = new Map(Object.entries(attrs));
    const dataset = {};
    return {
      dataset,
      get content() {
        return map.get('content') || '';
      },
      setAttribute(k, v) {
        map.set(k, String(v));
      },
      getAttribute(k) {
        return map.has(k) ? map.get(k) : null;
      },
      removeAttribute(k) {
        map.delete(k);
      }
    };
  };

  const html = createEl({ 'data-theme': 'auto' });
  const lightMeta = createEl({ name: 'theme-color', media: '(prefers-color-scheme: light)', content: '#F2F2F7' });
  const darkMeta = createEl({ name: 'theme-color', media: '(prefers-color-scheme: dark)', content: '#000000' });
  const mockDoc = {
    documentElement: html,
    querySelectorAll(sel) {
      return sel === 'meta[name="theme-color"]' ? [lightMeta, darkMeta] : [];
    }
  };

  applyDocumentTheme('LIGHT', mockDoc);
  assert.equal(html.getAttribute('data-theme'), 'light');
  assert.equal(lightMeta.getAttribute('media'), null);
  assert.equal(darkMeta.getAttribute('media'), 'not all');

  applyDocumentTheme('DARK', mockDoc);
  assert.equal(html.getAttribute('data-theme'), 'dark');
  assert.equal(darkMeta.getAttribute('media'), null);
  assert.equal(lightMeta.getAttribute('media'), 'not all');

  applyDocumentTheme('SYSTEM', mockDoc);
  assert.equal(html.getAttribute('data-theme'), 'auto');
  assert.equal(lightMeta.getAttribute('media'), '(prefers-color-scheme: light)');
  assert.equal(darkMeta.getAttribute('media'), '(prefers-color-scheme: dark)');
});

test('SonoraApi tryInvidiousTier prioritizes CORS-safe local=true ahead of IP-bound googlevideo.com streams', async () => {
  const originalFetch = globalThis.fetch;
  try {
    globalThis.fetch = async (url) => {
      const s = String(url);
      if (s.startsWith('https://echostreamz.com/api/v1/videos/dQw4w9WgXcQ')) {
        return new Response(
          JSON.stringify({
            title: 'Invidious Ordering Test',
            author: 'Artist',
            lengthSeconds: 180,
            adaptiveFormats: [
              {
                url: 'https://rr1---sn.googlevideo.com/videoplayback?mime=audio/mp4',
                bitrate: '128000',
                type: 'audio/mp4; codecs="mp4a.40.2"',
                encoding: 'aac'
              }
            ]
          }),
          { status: 200 }
        );
      }
      return new Response('err', { status: 502 });
    };

    const api = new SonoraApi();
    assert.equal(api._getInvidiousPool()[0], 'https://echostreamz.com');
    const excludePiped = new Set(api._getPipedPool());

    const defaultOrder = await api.getStreamInfo('dQw4w9WgXcQ', 'HIGH', {
      excludeGateways: excludePiped,
      preferProxied: false
    });
    assert.ok(defaultOrder.streamCandidates[0].includes('local=true'));
    assert.ok(defaultOrder.streamCandidates.some((u) => u.includes('googlevideo.com')));

    const proxiedFirst = await api.getStreamInfo('dQw4w9WgXcQ', 'HIGH', {
      excludeGateways: excludePiped,
      preferProxied: true
    });
    assert.ok(proxiedFirst.streamCandidates[0].includes('local=true'));
    assert.ok(proxiedFirst.streamCandidates.some((u) => u.includes('googlevideo.com')));
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('SonoraPlayer stops on initial playback failure without spinning gateways or auto-skipping and recovers via retryCurrentTrack', async () => {
  const { SonoraPlayer } = await import('../src/player.js');
  const storage = new SonoraStorage();
  await storage.init();

  const listeners = new Map();
  const mockAudio = {
    src: '',
    paused: true,
    currentTime: 0,
    duration: 200,
    playbackRate: 1,
    volume: 1,
    muted: false,
    setAttribute() {},
    removeAttribute() {},
    addEventListener(type, fn) {
      if (!listeners.has(type)) listeners.set(type, []);
      listeners.get(type).push(fn);
    },
    async emit(type) {
      for (const fn of listeners.get(type) || []) {
        await fn();
      }
    },
    async play() {
      if (this.src.includes('bad-')) {
        const err = new Error('Stream failed');
        err.name = 'NotSupportedError';
        throw err;
      }
      this.paused = false;
      await this.emit('play');
      await this.emit('canplay');
    },
    pause() {
      this.paused = true;
    },
    load() {}
  };

  const apiCalls = [];
  const fakeApi = {
    clearHealthCooldowns() {},
    reportStreamFailure() {},
    async getStreamInfo(id, _q, opts = {}) {
      apiCalls.push({
        id,
        quickStart: Boolean(opts.quickStart),
        preferProxied: Boolean(opts.preferProxied),
        excluded: Array.from(opts.excludeGateways || [])
      });
      if (!opts.preferProxied) {
        return {
          engine: 'audio',
          sourceType: 'piped',
          sourceKey: 'https://slow-gw.example',
          streamUrl: `https://slow-gw.example/${id}/bad-first.m4a`,
          streamCandidates: [
            `https://slow-gw.example/${id}/bad-first.m4a`,
            `https://slow-gw.example/${id}/bad-second.m4a`
          ],
          mimeType: 'audio/mp4'
        };
      }
      return {
        engine: 'audio',
        sourceType: 'invidious',
        sourceKey: 'https://fast-gw.example',
        streamUrl: `https://fast-gw.example/${id}/good.m4a`,
        streamCandidates: [`https://fast-gw.example/${id}/good.m4a`],
        mimeType: 'audio/mp4'
      };
    },
    async fetchLyrics() {
      return { synced: [], plain: '', source: '' };
    }
  };

  const player = new SonoraPlayer({
    api: fakeApi,
    storage,
    offline: null,
    recommendations: null,
    audioElement: mockAudio
  });

  const t1 = { id: 'first000001', title: 'Selected Track', artist: 'Artist', durationSeconds: 200 };
  const t2 = { id: 'second00002', title: 'Other Track', artist: 'Artist', durationSeconds: 200 };

  await player.playTrack(t1, [t1, t2]);

  // Must stop immediately after 1st API attempt without prefetching t2, stay on t1, and expose playbackError
  const t1InitialCalls = apiCalls.filter((c) => c.id === t1.id);
  const prefetchBeforeSuccess = apiCalls.filter((c) => c.id === t2.id);
  assert.equal(t1InitialCalls.length, 1);
  assert.equal(prefetchBeforeSuccess.length, 0);
  assert.equal(t1InitialCalls[0].quickStart, true);
  assert.equal(player.currentTrack.id, t1.id);
  assert.equal(player.isPlaying, false);
  assert.equal(player.isBuffering, false);
  assert.ok(player.getSnapshot().playbackError.length > 0);

  // Explicit Retry rotates past failed gateway, clears error, starts t1, and then prefetches t2
  await player.retryCurrentTrack({ rotateGateway: true });
  const t1AfterRetryCalls = apiCalls.filter((c) => c.id === t1.id);
  const prefetchAfterSuccess = apiCalls.filter((c) => c.id === t2.id);
  assert.equal(t1AfterRetryCalls.length, 2);
  assert.equal(prefetchAfterSuccess.length, 1);
  assert.equal(t1AfterRetryCalls[1].quickStart, false);
  assert.equal(t1AfterRetryCalls[1].preferProxied, true);
  assert.ok(t1AfterRetryCalls[1].excluded.includes('https://slow-gw.example'));
  assert.equal(player.currentTrack.id, t1.id);
  assert.equal(player.isPlaying, true);
  assert.equal(player.getSnapshot().playbackError, '');
  assert.equal(mockAudio.src, 'https://fast-gw.example/first000001/good.m4a');
});

test('SonoraApi.getStreamInfo quickStart skips duplicate cooldown-cleared full-pool re-sweep on failure', async () => {
  const originalFetch = globalThis.fetch;
  let fetchCount = 0;
  try {
    globalThis.fetch = async () => {
      fetchCount += 1;
      return new Response('down', { status: 502 });
    };

    const api = new SonoraApi();
    const totalNodes = api._getPipedPool().length + api._getInvidiousPool().length;

    await assert.rejects(() => api.getStreamInfo('dQw4w9WgXcQ', 'HIGH', { quickStart: true }));
    assert.equal(fetchCount, totalNodes);

    fetchCount = 0;
    await assert.rejects(() => api.getStreamInfo('dQw4w9WgXcQ', 'HIGH', { quickStart: false }));
    assert.equal(fetchCount, totalNodes * 2);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('SonoraPlayer falls back across pre-fetched streamCandidates on initial load without error or skipping', async () => {
  const { SonoraPlayer } = await import('../src/player.js');
  const storage = new SonoraStorage();
  await storage.init();

  const listeners = new Map();
  const playedUrls = [];
  const mockAudio = {
    src: '',
    paused: true,
    currentTime: 0,
    duration: 153,
    playbackRate: 1,
    volume: 1,
    muted: false,
    setAttribute() {},
    removeAttribute() {},
    addEventListener(type, fn) {
      if (!listeners.has(type)) listeners.set(type, []);
      listeners.get(type).push(fn);
    },
    async emit(type) {
      for (const fn of listeners.get(type) || []) {
        await fn();
      }
    },
    async play() {
      if (!this.src.startsWith('blob:')) {
        playedUrls.push(this.src);
      }
      if (this.src.includes('googlevideo-403')) {
        const err = new Error('Forbidden');
        err.name = 'NotSupportedError';
        throw err;
      }
      this.paused = false;
      await this.emit('play');
      await this.emit('canplay');
    },
    pause() {
      this.paused = true;
    },
    load() {}
  };

  let apiCalls = 0;
  const fakeApi = {
    clearHealthCooldowns() {},
    reportStreamFailure() {},
    async getStreamInfo(id) {
      apiCalls += 1;
      return {
        engine: 'audio',
        sourceType: 'invidious',
        sourceKey: 'https://echostreamz.com',
        streamUrl: `https://googlevideo-403.example/${id}.m4a`,
        streamCandidates: [
          `https://googlevideo-403.example/${id}.m4a`,
          `https://echostreamz.com/latest_version?id=${id}&itag=140&local=true`
        ],
        mimeType: 'audio/mp4'
      };
    },
    async fetchLyrics() {
      return { synced: [], plain: '', source: '' };
    }
  };

  const player = new SonoraPlayer({
    api: fakeApi,
    storage,
    offline: null,
    recommendations: null,
    audioElement: mockAudio
  });

  const t1 = { id: 'v6v6zXyFQVE', title: 'Ер жүрегі', artist: 'Бауыржан Нұрмұхан', durationSeconds: 153 };
  const t2 = { id: 'otherTrack1', title: 'Другой трек', artist: 'Artist', durationSeconds: 200 };

  await player.playTrack(t1, [t1, t2]);

  assert.equal(player.currentTrack.id, t1.id);
  assert.equal(player.isPlaying, true);
  assert.equal(player.getSnapshot().playbackError, '');
  assert.equal(apiCalls >= 1, true);
  assert.equal(
    mockAudio.src,
    'https://echostreamz.com/latest_version?id=v6v6zXyFQVE&itag=140&local=true'
  );
  assert.deepEqual(playedUrls, [
    'https://googlevideo-403.example/v6v6zXyFQVE.m4a',
    'https://echostreamz.com/latest_version?id=v6v6zXyFQVE&itag=140&local=true'
  ]);
});

test('SonoraOfflineManager cleanupCorruptTracks removes 3KB entries even when durationSeconds is 0 or cache entry is missing', async () => {
  const storage = new SonoraStorage();
  await storage.init();
  const mgr = new SonoraOfflineManager(storage);
  const origCaches = globalThis.caches;
  const storeMap = new Map();

  try {
    globalThis.caches = {
      async open() {
        return {
          async match(k) {
            return storeMap.get(k) || null;
          },
          async delete(k) {
            return storeMap.delete(k);
          }
        };
      }
    };

    await storage.saveDownloadedTrack({
      id: 'noDur3kb001',
      title: 'Corrupt Zero Dur',
      artist: 'A',
      durationSeconds: 0,
      sizeBytes: 3072,
      mimeType: 'audio/mp4',
      downloadedAt: Date.now()
    });
    storeMap.set(
      './offline-audio/noDur3kb001',
      new Response(new Uint8Array(3072), { status: 200, headers: { 'content-type': 'audio/mp4' } })
    );

    await storage.saveDownloadedTrack({
      id: 'orphanMeta1',
      title: 'Orphaned Meta',
      artist: 'A',
      durationSeconds: 180,
      sizeBytes: 4000000,
      mimeType: 'audio/mp4',
      downloadedAt: Date.now()
    });

    const cleaned = await mgr.cleanupCorruptTracks();
    assert.equal(cleaned, 2);
    assert.equal(mgr.isDownloaded('noDur3kb001'), false);
    assert.equal(mgr.isDownloaded('orphanMeta1'), false);
  } finally {
    globalThis.caches = origCaches;
  }
});
