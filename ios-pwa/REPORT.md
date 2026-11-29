# Отчёт исполнителя — Sonora (iOS PWA)

---

## Сделано

| ID задачи | Что изменено | Файлы | Статус |
|---|---|---|---|
| **N-1 / F-1** | Добавлен модуль навигации с `parseNavHash`, `buildNavHash` и синхронизацией через `history.pushState`/`replaceState`/`back()`/`popstate` с `baseHash` и `_suppressPopStateCount`. «Назад» последовательно закрывает модалку, плеер (включая свайп вниз) и вложенный экран без дублирующих записей истории. | `src/navigation.js`, `src/app.js` | Закрыто (тест #41) |
| **N-2** | Добавлена функция `reconcileNavigationState` в `render()`, `renderHeader()` и `renderMain()`: удаление активного плейлиста или переход на другую вкладку сбрасывают `selectedPlaylistId` и заголовок шапки. | `src/navigation.js`, `src/app.js` | Закрыто (тест #41) |
| **N-3** | Переключение `.tab-btn` сбрасывает вложенные состояния; повторное нажатие активной вкладки возвращает «Поиск» в корень и «Медиатеку» к списку. | `src/app.js` | Закрыто |
| **N-4** | Добавлен `_canSafelyRerenderMain()`, блокирующий перерисовку «Настроек» при событиях `online`/`offline`/SW, пока открыта модалка или фокус находится в поле ввода. | `src/app.js` | Закрыто |
| **N-5** | Разделена вертикальная/горизонтальная логика свайпа мини-плеера; добавлен класс `.keyboard-open` на `#app` для скрытия мини-плеера при открытой клавиатуре. | `src/app.js`, `styles.css` | Закрыто |
| **B-1 / B-2** | Удалён плейсхолдер `__BUILD_VERSION__`, заданы `CACHE_VERSION = 'v1.8.0'` и `CACHE_REV = '2026-11-29-v10'`, задокументировано правило обновления; `./src/navigation.js` добавлен в `SHELL_ASSETS`. | `sw.js` | Закрыто (тест #33) |
| **B-3** | Проведён аудит всех 28 мест `innerHTML`/`insertAdjacentHTML`: экранированы `pl.id`/`playlistEditPid`, удалены inline `style="..."` атрибуты (ширина баров переведена на `data-width-pct`). | `src/app.js`, `src/modals.js` | Закрыто (тест #34) |
| **B-4** | Усилена валидация `normalizeBackupPayload`, добавлен атомарный rollback в `importBackupObject`, лимит 15 МБ и очистка `input.value` в `finally`. | `src/security.js`, `src/storage.js`, `src/app.js` | Закрыто (тест #35) |
| **B-5 / F-2** | Исправлено распознавание `QuotaExceededError` в `formatUserErrorRu`; добавлены `getStaleCacheStats()` и `clearStaleCache()`, защита от повторного клика скачивания в `toggleOfflineTrack`, приоритет прямых потоков Invidious с эскалацией `preferProxied` при первом сбое шлюза. | `src/security.js`, `src/offline.js`, `src/storage.js`, `src/api.js`, `src/player.js`, `src/app.js` | Закрыто (тесты #36, #44) |
| **B-6** | Реализован полный цикл Shuffle без повторов (`_shuffleCyclePlayed`) и корректное сохранение позиции при смене источника (`>= 2` сек). | `src/player.js` | Закрыто (тест #37) |
| **B-7** | Добавлены счётчики `_pickerSearchSeq` и `_artistLoadSeq` для отбрасывания устаревших сетевых ответов при быстром вводе. | `src/app.js` | Закрыто |
| **B-8** | Усилена устойчивость `SonoraStorage` к `SecurityError` в Safari Private Mode (`memoryFallback`) и повреждённому JSON в `localStorage`. | `src/storage.js` | Закрыто (тест #38) |
| **B-9** | В `diversifyRecommendations` добавлена дедупликация одинаковых `track.id` и проверка на пустые/единичные массивы. | `src/recommendations.js` | Закрыто (тест #39) |
| **B-10 / B-11** | Разделены иконки `"any"` и `"maskable"`, `theme_color: "#000000"`, `applyDocumentTheme` синхронизирует `meta[name="theme-color"]` под `LIGHT`/`DARK`/`SYSTEM`, проверен `apple-touch-icon.png` (180×180 RGB), удалён запрет масштабирования. | `manifest.webmanifest`, `index.html`, `src/navigation.js`, `src/app.js` | Закрыто (тесты #40, #43) |
| **B-12 / F-3 / F-4** | Добавлены отступы `env(safe-area-inset-left/right)`, компактный landscape-режим, скрытие пустых недавних подсказок и контрастные статусы сети. | `styles.css`, `src/app.js` | Закрыто |
| **V-1…V-14** | Введена шкала `--z-*`, убраны `!important` вне `prefers-reduced-motion`, добавлены `:focus-visible`, увеличены шрифты до `>=11px`, поднята контрастность Light/Dark до `>=4.5:1`, добавлен `.ios-navbar.scrolled`, обложки `1:1`, слайдер `44px`, focus-trap + свайп-вниз в модалках, кнопка закрытия баннера обновления SW. | `styles.css`, `src/app.js` | Закрыто (тест #42 + аудит) |

---

## Не сделано / отложено

| ID | Причина | Рекомендация |
|---|---|---|
| **Визуальные скриншоты V-1…V-14 (раздел 4 ТЗ)** | В среде выполнения отсутствуют Chrome/Chromium, Playwright и `adb`/iOS-симулятор, поэтому снять живые скриншоты «до/после» на `390×844`, `375×667`, `768×1024`, `1280×800`, `844×390` автоматически невозможно. | Запустить `python3 -m http.server 8080` в `ios-pwa/` и выполнить визуальный прогон по чеклисту `QA_report.md` в Chrome DevTools (Light/Dark + Offline mode + `prefers-reduced-motion`) и в Safari standalone на реальном iPhone. |
| **Git-коммиты с номерами задач** | Рабочая копия поставляется в контейнере без локальной фиксации коммитов. | Разбить изменения на логические коммиты по группам (`N-1..N-5`, `B-1..B-12`, `V-1..V-14`, `F-1..F-4`, `tests`) перед пушем. |

---

## Новые дефекты, найденные в ходе работы

1. **Ярко-зелёная нижняя навигационная полоса на Android/Chrome (`P1`)**: в `manifest.webmanifest` стояло `"theme_color": "#1ED760"` (видно на пользовательских скриншотах Chrome). Исправлено заменой на `#000000`.
2. **Нарушение строгого CSP `style-src 'self'` при рендере статистики и мини-плеера (`P1`)**: в `modals.js` (`.stats-bar-fill`) и `app.js` использовались inline-атрибуты `style="..."`. Переведены на `data-width-pct` и JS DOM-свойство `element.style.width`, в `index.html` и HTML-шаблонах inline `style=` полностью отсутствуют.
3. **`QuotaExceededError` ошибочно определялся как «Слишком много запросов» (`P1`)**: `formatUserErrorRu` анализировал только `err.message`, игнорируя `err.name === 'QuotaExceededError'` (браузеры часто отдают `message: "Quota exceeded"`, который попадал под правило `rate limit | quota`). Исправлено объединением `err.name + err.message` в `src/security.js`.
4. **Заниженный контраст третичного текста, плейсхолдера и акцента в светлой и тёмной темах (`P1`)**: отдельные токены опускались ниже порога WCAG `4.5:1`. Скорректированы в `:root` и `html[data-theme="dark"]` (подтверждено тестом #42).
5. **Дублирование записей в `window.history` при закрытии модалок/плеера и рассинхрон `<meta name="theme-color">` (`P1`)**: программное закрытие модалок/плеера (кнопка, `Escape`, свайп вниз) оставляло лишний элемент в истории, а ручное переключение темы не обновляло `media` у `<meta name="theme-color">`. Исправлено в `navigation.js` и `app.js` (подтверждено тестом #43).
6. **Безусловный приоритет `local=true` прокси Invidious и ранняя блокировка двойного клика скачивания (`P1`)**: прямые потоки `adaptiveFormats` теперь пробуются первыми при `preferProxied=false`, а failover быстрее переключается на `preferProxied=true` (`extractorRetries >= 1`, тест #44); `toggleOfflineTrack` защищён от гонки при двойном нажатии.
7. **Долгая первичная загрузка и нежелательный автопереход на другой трек (`P0`)**: убран принудительный автопереход `next(true)` при ошибке загрузки/воспроизведения, добавлен режим `quickStart` в `getStreamInfo` без повторного двойного прохода пула, фоновые лирика и предзагрузка перенесены на старт звука (`_runDeferredPostPlayTasks`), добавлены `playbackError`, `retryCurrentTrack` и кнопка **«Повторить»** в полноэкранном и мини-плеере (тесты #22, #26, #45, #46).

---

## QA

Подробный отчёт проверок, матрицы навигации, расчёты контрастности WCAG 2.1 и полный аудит `innerHTML` находятся в [`./QA_report.md`](./QA_report.md).

---

## Риски

- **Обновление кэша Service Worker (`v1.8.0` / `2026-11-29-v10`)**: при уже открытой вкладке PWA старый `sw.js` может обслуживать кэш до активации нового воркера. Для мягкого применения в UI есть баннер обновления и кнопка закрытия; `sw.js` запрашивает `./index.html` и модули в режиме network-first с `cache: 'no-cache'`.
- **Hash-навигация (`#tab=...`) у пользователей с открытой старой сессией**: если PWA восстановлена без hash, `parseNavHash` безопасно падает на состояние по умолчанию (`home`); при несовпадении `playlist=` после удаления плейлиста `reconcileNavigationState` возвращает пользователя в корень `Медиатека`.
- **Safari Private Mode / квота браузера**: при недоступности `localStorage`/`IndexedDB` данные удерживаются в `memoryFallback` на время сессии и сбрасываются при закрытии вкладки (приложение не падает на белый экран, но оффлайн-аудио недоступно без Cache API).
