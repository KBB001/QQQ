import { formatUserErrorRu, sanitizeTrack } from './security.js';

const OFFLINE_CACHE_NAME = 'sonora-offline-audio-v1';
const CHUNK_READ_TIMEOUT_MS = 25000;
const MIN_OFFLINE_AUDIO_BYTES = 16 * 1024;

function cacheKeyForTrack(trackId) {
  return `./offline-audio/${encodeURIComponent(String(trackId || '').trim())}`;
}

export function isLikelyHlsUrl(url) {
  const s = String(url || '').toLowerCase();
  if (!s) return false;
  return (
    /\.m3u8(\?|#|$)/i.test(s) ||
    s.includes('mpegurl') ||
    s.includes('/manifest/hls') ||
    s.includes('hls_playlist')
  );
}

function isNonAudioMime(mime) {
  const mt = String(mime || '').toLowerCase().trim();
  if (!mt) return false;
  return (
    mt.startsWith('text/') ||
    mt.includes('html') ||
    mt.includes('json') ||
    mt.includes('xml') ||
    mt.includes('mpegurl') ||
    mt.includes('m3u8') ||
    mt.includes('javascript') ||
    mt.startsWith('image/')
  );
}

async function hasInvalidAudioPrefix(blob) {
  if (!blob) return true;
  try {
    const slice = typeof blob.slice === 'function' ? blob.slice(0, 160) : blob;
    const buf = await slice.arrayBuffer();
    const head = new TextDecoder('utf-8', { fatal: false })
      .decode(new Uint8Array(buf))
      .trim()
      .toLowerCase();
    if (!head) return false;
    return (
      head.startsWith('#extm3u') ||
      head.startsWith('#ext-x-') ||
      head.startsWith('<!doctype') ||
      head.startsWith('<html') ||
      head.startsWith('<?xml') ||
      head.startsWith('<head') ||
      head.startsWith('<body') ||
      head.startsWith('{') ||
      head.startsWith('[{')
    );
  } catch {
    return false;
  }
}

export function formatBytesRu(bytes) {
  const n = Number(bytes) || 0;
  if (n <= 0) return '0 КБ';
  if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1)} МБ`;
  return `${Math.max(1, Math.round(n / 1024))} КБ`;
}

export function buildSafeAudioFilename(track, mimeType = 'audio/mp4') {
  const cleanPart = (val, fallback) => {
    const cleaned = String(val ?? '')
      .replace(/[\\/:*?"<>|\u0000-\u001F]+/g, ' ')
      .replace(/\s+/g, ' ')
      .trim()
      .slice(0, 70);
    return cleaned || fallback;
  };
  const artist = cleanPart(track?.artist, 'Sonora');
  const title = cleanPart(track?.title, 'Track');
  const mt = String(mimeType || '').toLowerCase();
  let ext = 'm4a';
  if (mt.includes('mpeg') || mt.includes('mp3')) ext = 'mp3';
  else if (mt.includes('webm')) ext = 'webm';
  else if (mt.includes('ogg') || mt.includes('opus')) ext = 'ogg';
  else if (mt.includes('wav')) ext = 'wav';
  return `${artist} - ${title}.${ext}`;
}

async function readChunkWithTimeout(reader, timeoutMs) {
  let timerId = null;
  try {
    return await Promise.race([
      reader.read(),
      new Promise((_, reject) => {
        timerId = setTimeout(() => reject(new Error('Время ожидания загрузки истекло')), timeoutMs);
        timerId.unref?.();
      })
    ]);
  } finally {
    if (timerId) clearTimeout(timerId);
  }
}

export class SonoraOfflineManager {
  constructor(storage) {
    this.storage = storage;
    this.activeObjectUrls = new Map();
    this.downloadingIds = new Set();
    this.downloadProgress = new Map();
    this.activeControllers = new Map();
  }

  isSupported() {
    return typeof caches !== 'undefined';
  }

  isDownloaded(trackId) {
    return Boolean(this.storage?.downloadedTracks?.some((t) => t.id === trackId));
  }

  isDownloading(trackId) {
    return this.downloadingIds.has(trackId);
  }

  getProgress(trackId) {
    return this.downloadProgress.get(trackId) || null;
  }

  cancelDownload(trackId) {
    const controller = this.activeControllers.get(trackId);
    if (controller) {
      controller.abort();
      this.activeControllers.delete(trackId);
    }
    this.downloadingIds.delete(trackId);
    this.downloadProgress.delete(trackId);
  }

  async _validateCachedResponse(trackId, match) {
    if (!match) return null;
    const headerMime = match.headers?.get?.('content-type') || '';
    const blob = await match.blob();
    const meta = this.storage?.downloadedTracks?.find((t) => t.id === trackId);
    const effectiveMime = headerMime || meta?.mimeType || blob?.type || '';
    const invalidSize =
      !blob ||
      blob.size < 1024 ||
      (meta && (Number(meta.durationSeconds) || 0) > 10 && blob.size < MIN_OFFLINE_AUDIO_BYTES);

    if (invalidSize || isNonAudioMime(effectiveMime) || (await hasInvalidAudioPrefix(blob))) {
      await this.removeTrack(trackId).catch(() => {});
      return null;
    }
    return { blob, mimeType: effectiveMime || 'audio/mp4', meta };
  }

  async cleanupCorruptTracks() {
    const list = Array.isArray(this.storage?.downloadedTracks)
      ? [...this.storage.downloadedTracks]
      : [];
    if (list.length === 0) return 0;

    let removed = 0;
    const cache = this.isSupported() ? await caches.open(OFFLINE_CACHE_NAME).catch(() => null) : null;
    for (const item of list) {
      if (!item?.id) continue;
      const smallForDuration =
        Number(item.sizeBytes) > 0 &&
        Number(item.sizeBytes) < MIN_OFFLINE_AUDIO_BYTES &&
        (Number(item.durationSeconds) || 0) > 10;

      if (smallForDuration || isNonAudioMime(item.mimeType)) {
        await this.removeTrack(item.id);
        removed++;
        continue;
      }

      if (cache) {
        const match = await cache.match(cacheKeyForTrack(item.id)).catch(() => null);
        const checked = await this._validateCachedResponse(item.id, match);
        if (!checked) removed++;
      }
    }
    return removed;
  }

  async getOfflinePlaybackUrl(trackId) {
    if (!this.isSupported() || !trackId) return null;
    const cachedUrl = this.activeObjectUrls.get(trackId);
    if (cachedUrl) return cachedUrl;
    try {
      const cache = await caches.open(OFFLINE_CACHE_NAME);
      const match = await cache.match(cacheKeyForTrack(trackId));
      const checked = await this._validateCachedResponse(trackId, match);
      if (!checked) return null;
      const url = URL.createObjectURL(checked.blob);
      this.activeObjectUrls.set(trackId, url);
      return url;
    } catch {
      return null;
    }
  }

  async getOfflineBlobForExport(trackId) {
    if (!this.isSupported() || !trackId) {
      throw new Error('Оффлайн-кэш не поддерживается браузером');
    }
    const cache = await caches.open(OFFLINE_CACHE_NAME);
    const match = await cache.match(cacheKeyForTrack(trackId));
    if (!match) {
      throw new Error('Файл не найден в оффлайн-кэше');
    }
    const checked = await this._validateCachedResponse(trackId, match);
    if (!checked) {
      throw new Error('Сохранённый аудиофайл повреждён и был очищен');
    }
    const filename =
      checked.meta?.filename ||
      buildSafeAudioFilename(checked.meta || { id: trackId }, checked.mimeType);
    return { blob: checked.blob, filename, mimeType: checked.mimeType };
  }

  async downloadTrack(track, streamUrl, { onProgress = null, signal = null } = {}) {
    const clean = sanitizeTrack(track);
    if (!clean) throw new Error('Некорректный трек для сохранения');
    if (!this.isSupported()) throw new Error('Оффлайн-кэш не поддерживается браузером');
    if (!streamUrl) throw new Error('Прямой аудиопоток недоступен для оффлайн-сохранения');
    if (isLikelyHlsUrl(streamUrl)) {
      throw new Error('HLS-поток (.m3u8) не подходит для оффлайн-сохранения');
    }

    this.downloadingIds.add(clean.id);
    const localController = new AbortController();
    this.activeControllers.set(clean.id, localController);

    const onExternalAbort = () => localController.abort();
    if (signal) {
      if (signal.aborted) localController.abort();
      else signal.addEventListener('abort', onExternalAbort, { once: true });
    }

    this.downloadProgress.set(clean.id, { receivedBytes: 0, totalBytes: 0, percent: 0 });
    onProgress?.({ trackId: clean.id, receivedBytes: 0, totalBytes: 0, percent: 0 });

    const key = cacheKeyForTrack(clean.id);

    try {
      const resp = await fetch(streamUrl, { signal: localController.signal });
      if (!resp.ok) {
        throw new Error(`Ошибка загрузки аудио (HTTP ${resp.status})`);
      }

      const contentType = resp.headers.get('content-type') || 'audio/mp4';
      if (isNonAudioMime(contentType)) {
        try {
          await resp.body?.cancel?.();
        } catch {
          // Ignore cancel error
        }
        throw new Error('Источник вернул веб-страницу или плейлист вместо аудиофайла');
      }

      const totalBytes = Number(resp.headers.get('content-length')) || 0;
      if (totalBytes > 0 && totalBytes < MIN_OFFLINE_AUDIO_BYTES) {
        try {
          await resp.body?.cancel?.();
        } catch {
          // Ignore cancel error
        }
        throw new Error('Получен слишком маленький или неполный аудиофайл');
      }

      let blob = null;

      if (resp.body && typeof resp.body.getReader === 'function') {
        const reader = resp.body.getReader();
        const chunks = [];
        let receivedBytes = 0;
        let lastNotifyAt = 0;

        while (true) {
          const { done, value } = await readChunkWithTimeout(reader, CHUNK_READ_TIMEOUT_MS);
          if (done) break;
          if (value) {
            chunks.push(value);
            receivedBytes += value.byteLength;
            const now = Date.now();
            if (now - lastNotifyAt > 120) {
              lastNotifyAt = now;
              const percent = totalBytes > 0 ? Math.min(99, Math.round((receivedBytes / totalBytes) * 100)) : 0;
              const info = { receivedBytes, totalBytes, percent };
              this.downloadProgress.set(clean.id, info);
              onProgress?.({ trackId: clean.id, ...info });
            }
          }
        }
        blob = new Blob(chunks, { type: contentType });
      } else {
        blob = await resp.blob();
      }

      if (!blob || blob.size < MIN_OFFLINE_AUDIO_BYTES || (await hasInvalidAudioPrefix(blob))) {
        throw new Error('Получен пустой или повреждённый аудиофайл');
      }

      const finalType = contentType || blob.type || 'audio/mp4';
      const filename = buildSafeAudioFilename(clean, finalType);
      const cache = await caches.open(OFFLINE_CACHE_NAME);
      await cache.put(
        key,
        new Response(blob, {
          status: 200,
          headers: {
            'Content-Type': finalType,
            'Content-Length': String(blob.size)
          }
        })
      );

      const prev = this.activeObjectUrls.get(clean.id);
      if (prev) {
        URL.revokeObjectURL(prev);
        this.activeObjectUrls.delete(clean.id);
      }

      await this.storage?.saveDownloadedTrack?.({
        ...clean,
        filename,
        sizeBytes: blob.size,
        mimeType: finalType,
        downloadedAt: Date.now()
      });

      this.downloadProgress.set(clean.id, {
        receivedBytes: blob.size,
        totalBytes: blob.size,
        percent: 100
      });
      onProgress?.({ trackId: clean.id, receivedBytes: blob.size, totalBytes: blob.size, percent: 100 });
      return blob.size;
    } catch (err) {
      // Remove any partial/stale cache entry so aborted or broken downloads don't leave junk
      try {
        const cache = await caches.open(OFFLINE_CACHE_NAME);
        await cache.delete(key);
      } catch {
        // Ignore cleanup failure
      }
      if (err?.name === 'AbortError' || localController.signal.aborted) {
        throw err;
      }
      if (err?.name === 'QuotaExceededError') {
        throw new Error('Недостаточно памяти устройства для сохранения трека оффлайн. Освободите место в Настройках.');
      }
      throw new Error(formatUserErrorRu(err, 'Ошибка оффлайн-загрузки'));
    } finally {
      if (signal) signal.removeEventListener('abort', onExternalAbort);
      this.activeControllers.delete(clean.id);
      this.downloadingIds.delete(clean.id);
      this.downloadProgress.delete(clean.id);
    }
  }

  async downloadTrackWithCandidates(track, candidates = [], options = {}) {
    const list = Array.isArray(candidates)
      ? candidates.filter((u) => Boolean(u) && !isLikelyHlsUrl(u))
      : [];
    if (list.length === 0) {
      throw new Error('Нет доступного прямого аудиофайла для оффлайн-сохранения');
    }
    const prioritized = [...list].sort((a, b) => {
      const aScore = a.includes('local=true') || a.includes('audius') ? 0 : 1;
      const bScore = b.includes('local=true') || b.includes('audius') ? 0 : 1;
      return aScore - bScore;
    });

    let lastErr = null;
    for (const url of prioritized) {
      if (options?.signal?.aborted) {
        throw new Error('Загрузка отменена');
      }
      try {
        return await this.downloadTrack(track, url, options);
      } catch (err) {
        if (err?.name === 'AbortError' || options?.signal?.aborted) {
          throw err;
        }
        lastErr = err;
      }
    }
    throw lastErr || new Error('Браузер заблокировал скачивание потока (нет CORS)');
  }

  async removeTrack(trackId) {
    if (!trackId) return;
    this.cancelDownload(trackId);
    const prevUrl = this.activeObjectUrls.get(trackId);
    if (prevUrl) {
      URL.revokeObjectURL(prevUrl);
      this.activeObjectUrls.delete(trackId);
    }
    if (this.isSupported()) {
      try {
        const cache = await caches.open(OFFLINE_CACHE_NAME);
        await cache.delete(cacheKeyForTrack(trackId));
      } catch {
        // Ignore
      }
    }
    await this.storage?.removeDownloadedTrack?.(trackId);
  }

  async clearAll() {
    for (const id of Array.from(this.activeControllers.keys())) {
      this.cancelDownload(id);
    }
    for (const url of this.activeObjectUrls.values()) {
      URL.revokeObjectURL(url);
    }
    this.activeObjectUrls.clear();
    if (this.isSupported()) {
      await caches.delete(OFFLINE_CACHE_NAME).catch(() => {});
    }
    await this.storage?.clearDownloadedTracks?.();
  }

  getStats() {
    const list = this.storage?.downloadedTracks || [];
    const totalBytes = list.reduce((sum, item) => sum + (Number(item.sizeBytes) || 0), 0);
    return {
      count: list.length,
      totalBytes,
      formattedSize: formatBytesRu(totalBytes)
    };
  }

  _collectProtectedTrackIds() {
    const protectedIds = new Set();
    for (const f of this.storage?.library?.favorites || []) {
      if (f?.id) protectedIds.add(f.id);
    }
    for (const pl of this.storage?.library?.playlists || []) {
      for (const t of pl?.tracks || []) {
        if (t?.id) protectedIds.add(t.id);
      }
    }
    return protectedIds;
  }

  async getStaleCacheStats(maxAgeDays = 30, nowMs = Date.now()) {
    const list = Array.isArray(this.storage?.downloadedTracks) ? this.storage.downloadedTracks : [];
    const totalBytes = list.reduce((sum, item) => sum + (Number(item.sizeBytes) || 0), 0);
    const homeStats = this.storage?.getHomeCacheStats?.() || { moodCount: 0, trackCount: 0, approxBytes: 0 };
    const protectedIds = this._collectProtectedTrackIds();
    const cutoff = nowMs - Math.max(1, Number(maxAgeDays) || 30) * 24 * 60 * 60 * 1000;

    let staleTracks = [];
    for (const item of list) {
      if (!item?.id) continue;
      const smallCorrupt =
        Number(item.sizeBytes) > 0 &&
        Number(item.sizeBytes) < MIN_OFFLINE_AUDIO_BYTES &&
        (Number(item.durationSeconds) || 0) > 10;
      const oldUnpinned =
        Number(item.downloadedAt) > 0 &&
        Number(item.downloadedAt) < cutoff &&
        !protectedIds.has(item.id);
      if (smallCorrupt || isNonAudioMime(item.mimeType) || oldUnpinned) {
        staleTracks.push(item);
      }
    }

    let orphanCount = 0;
    if (this.isSupported()) {
      try {
        const cache = await caches.open(OFFLINE_CACHE_NAME);
        const keys = await cache.keys();
        const trackedKeys = new Set(list.map((t) => cacheKeyForTrack(t.id)));
        for (const req of keys) {
          const urlPath = req?.url || '';
          const matched = Array.from(trackedKeys).some((tk) => urlPath.endsWith(tk.replace('./', '/')));
          if (!matched) orphanCount += 1;
        }
      } catch {
        // Ignore cache enumeration errors
      }
    }

    const staleAudioBytes = staleTracks.reduce((sum, t) => sum + (Number(t.sizeBytes) || 0), 0);
    const totalCacheBytes = totalBytes + (homeStats.approxBytes || 0);
    return {
      totalAudioCount: list.length,
      totalAudioBytes: totalBytes,
      homeCacheBytes: homeStats.approxBytes || 0,
      homeCacheCount: homeStats.trackCount || 0,
      totalBytes: totalCacheBytes,
      staleTrackCount: staleTracks.length,
      orphanCount,
      staleBytes: staleAudioBytes + (homeStats.approxBytes || 0),
      formattedTotal: formatBytesRu(totalCacheBytes),
      formattedStale: formatBytesRu(staleAudioBytes + (homeStats.approxBytes || 0))
    };
  }

  async clearStaleCache({ maxAgeDays = 30, nowMs = Date.now(), includeHomeCache = true } = {}) {
    let removedCount = await this.cleanupCorruptTracks();
    const list = Array.isArray(this.storage?.downloadedTracks) ? [...this.storage.downloadedTracks] : [];
    const protectedIds = this._collectProtectedTrackIds();
    const cutoff = nowMs - Math.max(1, Number(maxAgeDays) || 30) * 24 * 60 * 60 * 1000;

    for (const item of list) {
      if (!item?.id) continue;
      const oldUnpinned =
        Number(item.downloadedAt) > 0 &&
        Number(item.downloadedAt) < cutoff &&
        !protectedIds.has(item.id);
      if (oldUnpinned) {
        await this.removeTrack(item.id);
        removedCount += 1;
      }
    }

    if (this.isSupported()) {
      try {
        const cache = await caches.open(OFFLINE_CACHE_NAME);
        const keys = await cache.keys();
        const trackedKeys = new Set((this.storage?.downloadedTracks || []).map((t) => cacheKeyForTrack(t.id)));
        for (const req of keys) {
          const urlPath = req?.url || '';
          const matched = Array.from(trackedKeys).some((tk) => urlPath.endsWith(tk.replace('./', '/')));
          if (!matched) {
            await cache.delete(req);
            removedCount += 1;
          }
        }
      } catch {
        // Ignore cache cleanup errors
      }
    }

    if (includeHomeCache && this.storage?.clearHomeCache) {
      await this.storage.clearHomeCache();
    }
    return removedCount;
  }
}
