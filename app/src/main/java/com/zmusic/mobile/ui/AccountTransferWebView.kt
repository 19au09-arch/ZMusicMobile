package com.zmusic.mobile.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.network.DpiBypass
import com.zmusic.mobile.network.MusicSourceRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

enum class TransferPlatform(
    val title: String,
    val shortCode: String,
    val loginUrl: String,
    val brandColor: Color,
    val hint: String
) {
    SOUNDCLOUD(
        title = "SoundCloud",
        shortCode = "SC",
        loginUrl = "https://soundcloud.com/signin",
        brandColor = Color(0xFFFF5500),
        hint = "Войдите в SoundCloud — ваши лайки и плейлисты загрузятся автоматически"
    ),
    SPOTIFY(
        title = "Spotify",
        shortCode = "S",
        loginUrl = "https://open.spotify.com/collection/tracks",
        brandColor = Color(0xFF1ED760),
        hint = "Войдите в Spotify и откройте «Любимые треки» или плейлист"
    ),
    VK(
        title = "VK Музыка",
        shortCode = "VK",
        loginUrl = "https://m.vk.com/audio",
        brandColor = Color(0xFF0077FF),
        hint = "Войдите в VK и откройте «Мою музыку» — треки соберутся сами"
    ),
    YOUTUBE(
        title = "YouTube Music",
        shortCode = "YT",
        loginUrl = "https://music.youtube.com/library/liked_music",
        brandColor = Color(0xFFFF2E4C),
        hint = "Войдите в Google и откройте «Понравившиеся» или плейлист"
    )
}

private const val CHROME_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.6478.122 Mobile Safari/537.36"

private const val CHROME_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

/**
 * Универсальный JS-перехватчик сети (fetch + XMLHttpRequest) + умный DOM-сканер.
 * Работает даже при 100% обфусцированных CSS-классах (современный VKUI / React / Spotify / SoundCloud / YouTube Music)!
 */
private fun buildNetworkHookAndScannerJs(platform: TransferPlatform): String {
    val platformKey = platform.name
    return """
        (function() {
          var PLATFORM = '$platformKey';
          function clean(s) {
            return String(s || '')
              .replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&#x27;/g, "'")
              .replace(/\s+/g, ' ').trim();
          }
          function sendTracks(list) {
            if (!list || !list.length || !window.ZMusicBridge) return;
            try { window.ZMusicBridge.onTracksChunk(JSON.stringify(list), document.title || PLATFORM); } catch(e) {}
          }
          function sendDirectTracks(list) {
            if (!list || !list.length || !window.ZMusicBridge) return;
            try { window.ZMusicBridge.onDirectTracksChunk(JSON.stringify(list), document.title || PLATFORM); } catch(e) {}
          }
          function sendBearer(tok) {
            if (!tok || !window.ZMusicBridge) return;
            try { window.ZMusicBridge.onAuthToken(String(tok)); } catch(e) {}
          }
          function inspectUrlForScClientId(url) {
            if (PLATFORM !== 'SOUNDCLOUD' || !url || !window.ZMusicBridge) return;
            try {
              var m = String(url).match(/[?&]client_id=([a-zA-Z0-9]{20,44})/);
              if (m && m[1] && window.__zmLastScCid !== m[1]) {
                window.__zmLastScCid = m[1];
                window.ZMusicBridge.onSoundCloudClientId(m[1]);
              }
            } catch(e) {}
          }

          // Проверяем уже загруженные сетевые ресурсы SoundCloud на наличие client_id
          if (PLATFORM === 'SOUNDCLOUD' && window.performance && performance.getEntriesByType) {
            try {
              var entries = performance.getEntriesByType('resource') || [];
              for (var r = entries.length - 1; r >= 0; r--) {
                var rName = entries[r] && entries[r].name || '';
                if (rName.indexOf('client_id=') >= 0) {
                  inspectUrlForScClientId(rName);
                  break;
                }
              }
            } catch(e) {}
          }

          // Рекурсивный извлекатель треков из любых JSON-ответов VK / SoundCloud / Spotify / YouTube
          function extractFromJsonPayload(text) {
            if (!text || text.length < 20 || text.length > 3500000) return;
            var body = text.trim();
            if (body.indexOf('<!--') === 0) {
              var braceIdx = body.indexOf('{');
              var arrIdx = body.indexOf('[');
              var cut = (braceIdx >= 0 && (arrIdx < 0 || braceIdx < arrIdx)) ? braceIdx : arrIdx;
              if (cut >= 0) body = body.slice(cut);
            }
            var parsed = null;
            try { parsed = JSON.parse(body); } catch(e) { return; }
            var found = [];
            var seen = new Set();
            var directOut = [];
            var directSeen = new Set();
            function add(artist, title) {
              var a = clean(artist), t = clean(title);
              if (!t || t.length < 1 || t.length > 160) return;
              if (a.length > 120) a = a.slice(0, 120);
              var line = (a && t.toLowerCase().indexOf(a.toLowerCase()) < 0) ? (a + ' — ' + t) : t;
              var k = line.toLowerCase();
              if (!seen.has(k)) { seen.add(k); found.push(line); }
            }
            function addDirect(obj, key) {
              if (!key || directSeen.has(key)) return;
              directSeen.add(key);
              directOut.push(obj);
            }

            var visited = 0;
            function walk(node, depth) {
              if (!node || depth > 14 || visited > 14000) return;
              visited++;
              if (Array.isArray(node)) {
                // Классический массив трека VK al_audio.php: [audioId, ownerId, ..., title, artist, duration, ...]
                if (PLATFORM === 'VK' && node.length >= 6 &&
                    typeof node[0] === 'number' && typeof node[1] === 'number' &&
                    typeof node[3] === 'string' && typeof node[4] === 'string' &&
                    typeof node[5] === 'number' && node[5] >= 25 && node[5] <= 1800) {
                  add(node[4], node[3]);
                  return;
                }
                for (var i = 0; i < node.length; i++) walk(node[i], depth + 1);
                return;
              }
              if (typeof node === 'object') {
                // VK API audio object: { artist, title, duration }
                if (typeof node.artist === 'string' && typeof node.title === 'string' &&
                    (typeof node.duration === 'number' || typeof node.owner_id === 'number')) {
                  add(node.artist, node.title);
                }
                // SoundCloud track object: сохраняем нативный трек с media.transcodings!
                if (typeof node.title === 'string' && node.user && typeof node.user.username === 'string' &&
                    (node.kind === 'track' || typeof node.playback_count === 'number' || node.media)) {
                  add(node.user.username, node.title);
                  if (PLATFORM === 'SOUNDCLOUD' && typeof node.id === 'number' && node.id > 0 && node.media) {
                    addDirect({
                      src: 'SC',
                      scRaw: {
                        id: node.id,
                        title: node.title,
                        duration: node.duration || 0,
                        full_duration: node.full_duration || node.duration || 0,
                        artwork_url: node.artwork_url || '',
                        track_authorization: node.track_authorization || '',
                        user: { username: node.user.username, avatar_url: node.user.avatar_url || '' },
                        media: node.media
                      }
                    }, 'sc_' + node.id);
                  }
                }
                // Spotify Web / GraphQL track object
                if (typeof node.name === 'string' && Array.isArray(node.artists) && node.artists.length > 0) {
                  var arts = node.artists.map(function(x){ return x && (x.name || (x.profile && x.profile.name)) || ''; }).filter(Boolean).join(', ');
                  if (arts && (node.duration_ms || node.uri && String(node.uri).indexOf(':track:') >= 0)) {
                    add(arts, node.name);
                  }
                }
                if (node.trackUnion && typeof node.trackUnion.name === 'string') {
                  var tu = node.trackUnion;
                  var items = (tu.artists && tu.artists.items) || (tu.firstArtist && tu.firstArtist.items) || [];
                  var a2 = items.map(function(x){ return x && x.profile && x.profile.name || ''; }).filter(Boolean).join(', ');
                  if (a2) add(a2, tu.name);
                }
                // YouTube Music musicResponsiveListItemRenderer — сразу с videoId!
                if (node.musicResponsiveListItemRenderer && node.musicResponsiveListItemRenderer.flexColumns) {
                  try {
                    var mr = node.musicResponsiveListItemRenderer;
                    var cols = mr.flexColumns;
                    var t0 = cols[0].musicResponsiveListItemFlexColumnRenderer.text.runs[0].text;
                    var a0 = cols[1] ? cols[1].musicResponsiveListItemFlexColumnRenderer.text.runs[0].text : '';
                    if (t0) {
                      add(a0, t0);
                      var vid = (mr.playlistItemData && mr.playlistItemData.videoId) || '';
                      if (!vid && mr.overlay && mr.overlay.musicItemThumbnailOverlayRenderer) {
                        var ov = mr.overlay.musicItemThumbnailOverlayRenderer;
                        vid = (ov.content && ov.content.musicPlayButtonRenderer &&
                               ov.content.musicPlayButtonRenderer.playNavigationEndpoint &&
                               ov.content.musicPlayButtonRenderer.playNavigationEndpoint.watchEndpoint &&
                               ov.content.musicPlayButtonRenderer.playNavigationEndpoint.watchEndpoint.videoId) || '';
                      }
                      if (PLATFORM === 'YOUTUBE' && vid && vid.length === 11) {
                        var thArr = mr.thumbnail && mr.thumbnail.musicThumbnailRenderer &&
                                    mr.thumbnail.musicThumbnailRenderer.thumbnail &&
                                    mr.thumbnail.musicThumbnailRenderer.thumbnail.thumbnails;
                        var thUrl = (thArr && thArr.length) ? (thArr[thArr.length - 1].url || '') : '';
                        addDirect({ src: 'YT', vid: vid, title: clean(t0), artist: clean(a0), thumb: thUrl }, 'yt_' + vid);
                      }
                    }
                  } catch(e) {}
                }
                if (PLATFORM === 'YOUTUBE' && node.playlistPanelVideoRenderer && node.playlistPanelVideoRenderer.videoId) {
                  try {
                    var pv = node.playlistPanelVideoRenderer;
                    var pVid = pv.videoId;
                    var pTitle = pv.title && pv.title.runs && pv.title.runs[0] && pv.title.runs[0].text || '';
                    var pArt = pv.shortBylineText && pv.shortBylineText.runs && pv.shortBylineText.runs[0] && pv.shortBylineText.runs[0].text || '';
                    if (pVid.length === 11 && pTitle) {
                      add(pArt, pTitle);
                      addDirect({ src: 'YT', vid: pVid, title: clean(pTitle), artist: clean(pArt), thumb: '' }, 'yt_' + pVid);
                    }
                  } catch(e) {}
                }
                var keys = Object.keys(node);
                for (var j = 0; j < keys.length; j++) {
                  var k = keys[j];
                  if (k === 'waveform' || k === 'thumbnails' || k === 'lyrics') continue;
                  walk(node[k], depth + 1);
                }
              }
            }
            walk(parsed, 0);
            if (directOut.length > 0) sendDirectTracks(directOut);
            if (found.length > 0) sendTracks(found);
          }

          // 1. Установка перехватчика window.fetch и XMLHttpRequest (1 раз на документ)
          if (!window.__zmNetHooked) {
            window.__zmNetHooked = true;
            try {
              var origFetch = window.fetch;
              window.fetch = function(input, init) {
                try {
                  var reqUrl = (typeof input === 'string') ? input : (input && input.url || '');
                  inspectUrlForScClientId(reqUrl);
                  var h = init && init.headers;
                  if (h) {
                    var auth = (typeof h.get === 'function') ? (h.get('Authorization') || h.get('authorization')) : (h.Authorization || h.authorization);
                    if (auth && String(auth).indexOf('Bearer ') === 0) sendBearer(String(auth).slice(7));
                  }
                } catch(e) {}
                return origFetch.apply(this, arguments).then(function(resp) {
                  try {
                    var url = (typeof input === 'string') ? input : (input && input.url || '');
                    if (url && (url.indexOf('audio') >= 0 || url.indexOf('track') >= 0 || url.indexOf('like') >= 0 ||
                        url.indexOf('playlist') >= 0 || url.indexOf('catalog') >= 0 || url.indexOf('youtubei') >= 0 ||
                        url.indexOf('pathfinder') >= 0 || url.indexOf('soundcloud') >= 0 || url.indexOf('vk.com') >= 0 ||
                        url.indexOf('vk.ru') >= 0 || url.indexOf('music') >= 0 || url.indexOf('section') >= 0)) {
                      resp.clone().text().then(extractFromJsonPayload).catch(function(){});
                    }
                  } catch(e) {}
                  return resp;
                });
              };
            } catch(e) {}

            try {
              var origOpen = XMLHttpRequest.prototype.open;
              var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
              var origSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function(m, url) {
                this.__zmUrl = String(url || '');
                inspectUrlForScClientId(this.__zmUrl);
                return origOpen.apply(this, arguments);
              };
              XMLHttpRequest.prototype.setRequestHeader = function(k, v) {
                try {
                  if (String(k).toLowerCase() === 'authorization' && String(v).indexOf('Bearer ') === 0) {
                    sendBearer(String(v).slice(7));
                  }
                } catch(e) {}
                return origSetHeader.apply(this, arguments);
              };
              XMLHttpRequest.prototype.send = function() {
                this.addEventListener('load', function() {
                  try {
                    var u = this.__zmUrl || '';
                    if (u.indexOf('audio') >= 0 || u.indexOf('track') >= 0 || u.indexOf('like') >= 0 ||
                        u.indexOf('playlist') >= 0 || u.indexOf('catalog') >= 0 || u.indexOf('vk.com') >= 0 ||
                        u.indexOf('vk.ru') >= 0 || u.indexOf('section') >= 0 ||
                        u.indexOf('soundcloud') >= 0 || u.indexOf('spotify') >= 0 || u.indexOf('youtubei') >= 0) {
                      extractFromJsonPayload(this.responseText || '');
                    }
                  } catch(e) {}
                });
                return origSend.apply(this, arguments);
              };
            } catch(e) {}
          }

          // 2. Умный DOM-сканер (классические селекторы + универсальный поиск строк по таймкоду M:SS!)
          var domOut = [];
          var domSeen = new Set();
          function addDom(a, t) {
            var ca = clean(a), ct = clean(t);
            if (!ct || ct.length < 1 || ct.length > 140) return;
            if (/^\d{1,2}:\d{2}$/.test(ct)) return;
            var line = (ca && ct.toLowerCase().indexOf(ca.toLowerCase()) < 0) ? (ca + ' — ' + ct) : ct;
            var k = line.toLowerCase();
            if (!domSeen.has(k)) { domSeen.add(k); domOut.push(line); }
          }

          // VK data-audio / классические элементы
          document.querySelectorAll('[data-audio], .audio_item, .audio_row').forEach(function(el) {
            var attr = el.getAttribute('data-audio');
            if (attr && attr.charAt(0) === '[') {
              try {
                var arr = JSON.parse(attr);
                if (arr && arr.length >= 5) { addDom(arr[4], arr[3]); return; }
              } catch(e) {}
            }
            var tEl = el.querySelector('.ai_title, .audio_row__title_inner, .audio_row__title');
            var aEl = el.querySelector('.ai_artist, .audio_row__performers');
            if (tEl) addDom(aEl ? aEl.textContent : '', tEl.textContent);
          });

          // SoundCloud DOM + __sc_hydration
          document.querySelectorAll('.soundList__item, .trackList__item, .playableTile, article').forEach(function(el) {
            var tEl = el.querySelector('.soundTitle__title, .trackItem__trackTitle, [class*="title"] a, h2 a');
            var aEl = el.querySelector('.soundTitle__username, .trackItem__username, [class*="username"]');
            if (tEl) addDom(aEl ? aEl.textContent : '', tEl.textContent);
          });
          if (Array.isArray(window.__sc_hydration)) {
            try { extractFromJsonPayload(JSON.stringify(window.__sc_hydration)); } catch(e) {}
          }

          // Spotify DOM
          document.querySelectorAll('[data-testid="tracklist-row"]').forEach(function(row) {
            var tEl = row.querySelector('a[href*="/track/"] div, [data-testid="internal-track-link"] div, div[dir="auto"]');
            var arts = [];
            row.querySelectorAll('a[href*="/artist/"]').forEach(function(al){ var x = clean(al.textContent); if (x) arts.push(x); });
            if (tEl) addDom(arts.join(', '), tEl.textContent);
          });

          // YouTube Music DOM (включая прямой сбор videoId для переноса без повторного поиска!)
          var ytDirectDom = [];
          var ytDirectSeen = new Set();
          document.querySelectorAll('ytmusic-responsive-list-item-renderer, ytm-music-responsive-list-item-renderer').forEach(function(row) {
            var tEl = row.querySelector('.title, yt-formatted-string.title');
            var subEl = row.querySelector('.secondary-flex-columns yt-formatted-string, .secondary-flex-columns a');
            var artTxt = subEl ? String(subEl.textContent || '').split('•')[0] : '';
            if (tEl) {
              addDom(artTxt, tEl.textContent);
              var linkEl = row.querySelector('a[href*="watch?v="]');
              if (linkEl) {
                var mVid = String(linkEl.getAttribute('href') || '').match(/[?&]v=([a-zA-Z0-9_-]{11})/);
                if (mVid && mVid[1] && !ytDirectSeen.has(mVid[1])) {
                  ytDirectSeen.add(mVid[1]);
                  var imgEl = row.querySelector('img');
                  ytDirectDom.push({
                    src: 'YT',
                    vid: mVid[1],
                    title: clean(tEl.textContent),
                    artist: clean(artTxt),
                    thumb: imgEl ? (imgEl.getAttribute('src') || '') : ''
                  });
                }
              }
            }
          });
          if (ytDirectDom.length > 0) sendDirectTracks(ytDirectDom);

          // Универсальная эвристика для VKUI / новых React-вёрсток: ищем элементы с длительностью вида 2:45
          if (domOut.length < 3) {
            var durRe = /^\d{1,2}:\d{2}$/;
            var allNodes = document.querySelectorAll('span, div, time');
            var checkedParents = new Set();
            for (var n = 0; n < allNodes.length && domOut.length < 250; n++) {
              var nd = allNodes[n];
              if (nd.children.length > 0) continue;
              var txt = (nd.textContent || '').trim();
              if (!durRe.test(txt)) continue;
              var row = nd.parentElement;
              for (var up = 0; up < 4 && row; up++) {
                var rH = row.getBoundingClientRect ? row.getBoundingClientRect().height : 0;
                if (rH >= 40 && rH <= 115 && row.innerText && row.innerText.indexOf('\n') >= 0) break;
                row = row.parentElement;
              }
              if (!row || checkedParents.has(row)) continue;
              checkedParents.add(row);
              var lines = (row.innerText || '').split('\n').map(clean).filter(function(l) {
                return l.length >= 1 && l.length <= 120 && !durRe.test(l) && l !== 'E' && l !== '•';
              });
              if (lines.length >= 2) {
                // В VK и Spotify обычно строка 0 = название, строка 1 = артист (в SoundCloud наоборот — поиск справится в любом порядке!)
                addDom(lines[1], lines[0]);
              }
            }
          }

          if (domOut.length > 0) sendTracks(domOut);
        })();
    """.trimIndent()
}

/**
 * Полноэкранный WebView для входа в аккаунт SoundCloud / Spotify / VK / YouTube Music:
 * - Читает HttpOnly oauth_token SoundCloud напрямую через Android CookieManager (100% надёжность!);
 * - Перехватывает fetch/XHR JSON-ответы VK, Spotify, SoundCloud и YouTube Music;
 * - Использует умный DOM-сканер для обфусцированных интерфейсов VKUI/React.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PlatformAccountTransferDialog(
    platform: TransferPlatform,
    accent: Color,
    likedIdsSnapshot: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onTransferDirectTracks: (playlistName: String, tracks: List<TrackItem>, alsoLike: Boolean) -> Unit,
    onTransferCollectedLines: (playlistName: String, rawTrackLines: String, alsoLike: Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val collectedLines = remember { mutableStateListOf<String>() }
    val directTracks = remember { mutableStateListOf<TrackItem>() }
    val seenLower = remember { HashSet<String>() }

    var detectedTitle by remember { mutableStateOf("${platform.title} • Моя музыка") }
    var statusText by remember { mutableStateOf(platform.hint) }
    var alsoLike by remember { mutableStateOf(true) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    var scTokenFetched by remember { mutableStateOf(false) }
    var scNavigatedToLikes by remember { mutableStateOf(false) }
    var spTokenFetched by remember { mutableStateOf(false) }
    var autoScrollEnabled by remember { mutableStateOf(false) }
    var webProxyActive by remember { mutableStateOf(false) }

    val hookJs = remember(platform) { buildNetworkHookAndScannerJs(platform) }

    // Пробрасываем WebView через наш локальный ByeDPI мост (127.0.0.1) в Dispatchers.IO без блокировки UI-потока!
    val proxyApplied = remember(platform) { AtomicBoolean(false) }
    val disposed = remember(platform) { AtomicBoolean(false) }
    LaunchedEffect(platform) {
        val needsBypass = platform != TransferPlatform.VK && DpiBypass.isEnabled()
        if (needsBypass && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            val port = withContext(Dispatchers.IO) { DpiBypass.getLocalHttpBridgePort() }
            if (port > 0 && !disposed.get()) {
                try {
                    val cfg = ProxyConfig.Builder()
                        .addProxyRule("http://127.0.0.1:$port")
                        .addBypassRule("*.yandex.*")
                        .addBypassRule("*.vk.com")
                        .addBypassRule("*.vk.ru")
                        .addBypassRule("127.0.0.1")
                        .addBypassRule("localhost")
                        .build()
                    ProxyController.getInstance().setProxyOverride(cfg, { it.run() }, {
                        if (!disposed.get()) {
                            proxyApplied.set(true)
                            webProxyActive = true
                            webViewRef?.post { webViewRef?.reload() }
                        } else {
                            try {
                                ProxyController.getInstance().clearProxyOverride({ it.run() }, {})
                            } catch (_: Exception) {}
                        }
                    })
                } catch (_: Exception) {}
            }
        }
    }
    DisposableEffect(platform) {
        onDispose {
            disposed.set(true)
            try {
                webViewRef?.removeJavascriptInterface("ZMusicBridge")
                webViewRef?.stopLoading()
                webViewRef?.destroy()
                webViewRef = null
            } catch (_: Exception) {}
            try { CookieManager.getInstance().flush() } catch (_: Exception) {}
            if (proxyApplied.compareAndSet(true, false) && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                try {
                    ProxyController.getInstance().clearProxyOverride({ it.run() }, {})
                } catch (_: Exception) {}
            }
        }
    }

    // Автопрокрутка страницы для подгрузки всех треков в длинных списках VK / Spotify / SoundCloud / YouTube
    LaunchedEffect(autoScrollEnabled, webViewRef) {
        while (autoScrollEnabled) {
            delay(650L)
            webViewRef?.evaluateJavascript(
                "(function(){window.scrollBy(0, Math.max(420, window.innerHeight * 0.75)); var el=document.querySelector('[data-testid=\"track-list\"], .os-viewport, main'); if(el && el.scrollTop !== undefined){ el.scrollTop += 520; }})();",
                null
            )
        }
    }

    fun checkNativeCookiesAndScan() {
        val cm = CookieManager.getInstance()
        if (platform == TransferPlatform.SOUNDCLOUD && !scTokenFetched) {
            val cookieStr = listOf(
                cm.getCookie("https://soundcloud.com"),
                cm.getCookie("https://m.soundcloud.com"),
                cm.getCookie("https://api-v2.soundcloud.com")
            ).filterNotNull().joinToString("; ")
            val m = Regex("""(?:^|;\s*)oauth_token=([^;]+)""").find(cookieStr)
            if (m != null) {
                val rawTok = try {
                    URLDecoder.decode(m.groupValues[1].trim(), "UTF-8")
                } catch (_: Exception) {
                    m.groupValues[1].trim()
                }
                if (rawTok.length >= 12) {
                    scTokenFetched = true
                    statusText = "Вход в SoundCloud выполнен! Загружаем лайки и плейлисты..."
                    scope.launch {
                        val (plTitle, tracks) = MusicSourceRouter.fetchSoundCloudAccountLibrary(rawTok, likedIdsSnapshot)
                        if (tracks.isNotEmpty()) {
                            detectedTitle = plTitle
                            val existing = directTracks.map { it.id }.toHashSet()
                            tracks.filter { it.id !in existing }.forEach { directTracks.add(it) }
                            statusText = "Загружено ${directTracks.size} треков из аккаунта SoundCloud ✓"
                        } else {
                            scTokenFetched = false
                            if (!scNavigatedToLikes) {
                                scNavigatedToLikes = true
                                statusText = "Открываем ваши Likes в SoundCloud..."
                                webViewRef?.loadUrl("https://soundcloud.com/you/likes")
                            } else {
                                statusText = "Откройте раздел «Likes» или свой плейлист в SoundCloud и прокрутите вниз"
                            }
                        }
                    }
                }
            }
        }
        webViewRef?.evaluateJavascript(hookJs, null)
    }

    LaunchedEffect(webViewRef, platform) {
        while (true) {
            delay(1600L)
            checkNativeCookiesAndScan()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            } catch (_: Exception) {}
        }
    }

    val totalFound = maxOf(directTracks.size, collectedLines.size)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0B10))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // --- Верхняя панель ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF12141E))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(platform.brandColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = platform.shortCode,
                        color = if (platform == TransferPlatform.SPOTIFY) Color.Black else Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Вход в ${platform.title}",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (totalFound > 0) "Найдено треков: $totalFound${if (autoScrollEnabled) " • автопрокрутка..." else ""}" else statusText,
                        color = if (totalFound > 0) platform.brandColor else YandexColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (autoScrollEnabled) platform.brandColor.copy(alpha = 0.25f) else Color(0xFF1F2333),
                    border = BorderStroke(1.dp, if (autoScrollEnabled) platform.brandColor else Color(0x28FFFFFF)),
                    modifier = Modifier.bounceClick(pressedScale = 0.93f) { autoScrollEnabled = !autoScrollEnabled }
                ) {
                    Text(
                        text = if (autoScrollEnabled) "Стоп" else "Авто ↓",
                        color = if (autoScrollEnabled) platform.brandColor else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                IconButton(onClick = { checkNativeCookiesAndScan() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Собрать треки", tint = Color.White)
                }
            }

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    color = platform.brandColor,
                    trackColor = Color(0x22FFFFFF),
                    modifier = Modifier.fillMaxWidth().height(2.5.dp)
                )
            }

            // --- Встроенный браузер WebView ---
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        val trustedOriginSuffixes = listOf(
                            "soundcloud.com",
                            "sndcdn.com",
                            "spotify.com",
                            "scdn.co",
                            "youtube.com",
                            "google.com",
                            "accounts.google.com",
                            "vk.com",
                            "vk.ru",
                            "vkid.com",
                            "id.vk.com",
                            "id.vk.ru"
                        )
                        fun isTrustedTransferUrl(rawUrl: String?): Boolean {
                            if (rawUrl.isNullOrBlank() || !rawUrl.startsWith("https://", ignoreCase = true)) return false
                            val host = try { android.net.Uri.parse(rawUrl).host?.lowercase()?.trimEnd('.') } catch (_: Exception) { null }
                                ?: return false
                            return trustedOriginSuffixes.any { suf -> host == suf || host.endsWith(".$suf") }
                        }

                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.setGeolocationEnabled(false)
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.setSupportMultipleWindows(false)
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            settings.safeBrowsingEnabled = true
                        }
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.userAgentString = when (platform) {
                            TransferPlatform.SPOTIFY -> CHROME_DESKTOP_UA
                            TransferPlatform.SOUNDCLOUD, TransferPlatform.VK, TransferPlatform.YOUTUBE -> CHROME_MOBILE_UA
                        }

                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun onSoundCloudClientId(cid: String) {
                                if (cid.length in 20..44 && Regex("^[A-Za-z0-9_-]+$").matches(cid)) {
                                    post {
                                        if (isTrustedTransferUrl(url)) {
                                            MusicSourceRouter.updateSoundCloudClientId(cid)
                                            checkNativeCookiesAndScan()
                                        }
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onDirectTracksChunk(jsonArrStr: String, pageTitle: String) {
                                try {
                                    val arr = JSONArray(jsonArrStr)
                                    val parsedDirect = ArrayList<TrackItem>(arr.length())
                                    for (i in 0 until arr.length()) {
                                        val obj = arr.optJSONObject(i) ?: continue
                                        when (obj.optString("src")) {
                                            "SC" -> {
                                                val scRaw = obj.optJSONObject("scRaw") ?: continue
                                                MusicSourceRouter.parseSoundCloudTrackPublic(scRaw, likedIdsSnapshot)
                                                    ?.let { parsedDirect.add(it) }
                                            }
                                            "YT" -> {
                                                val vid = obj.optString("vid").trim()
                                                val title = obj.optString("title").trim()
                                                val artist = obj.optString("artist").trim().ifBlank { "YouTube Music" }
                                                val thumb = obj.optString("thumb").trim()
                                                    .ifBlank { "https://i.ytimg.com/vi/$vid/hqdefault.jpg" }
                                                if (vid.length == 11 && title.isNotBlank()) {
                                                    val tid = "yt_$vid"
                                                    parsedDirect.add(
                                                        TrackItem(
                                                            id = tid,
                                                            title = title,
                                                            artist = artist,
                                                            albumTitle = "YouTube Music",
                                                            durationMs = 0L,
                                                            coverUrl = thumb.replace("w120-h120", "w544-h544").replace("w60-h60", "w544-h544"),
                                                            thumbUrl = thumb,
                                                            liked = likedIdsSnapshot.contains(tid),
                                                            source = MusicSource.YOUTUBE,
                                                            sourceMeta = vid
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (parsedDirect.isNotEmpty()) {
                                        post {
                                            if (pageTitle.isNotBlank() && directTracks.isEmpty()) {
                                                val cleanTitle = pageTitle
                                                    .substringBefore(" | ")
                                                    .substringBefore(" — ")
                                                    .trim()
                                                if (cleanTitle.length in 2..48) {
                                                    detectedTitle = "${platform.title} • $cleanTitle"
                                                }
                                            }
                                            val existingIds = directTracks.map { it.id }.toHashSet()
                                            parsedDirect.forEach { tr ->
                                                if (existingIds.add(tr.id)) directTracks.add(tr)
                                            }
                                        }
                                    }
                                } catch (_: Exception) {}
                            }

                            @JavascriptInterface
                            fun onAuthToken(bearer: String) {
                                if (platform == TransferPlatform.SPOTIFY && bearer.length in 20..2048) {
                                    post {
                                        if (!isTrustedTransferUrl(url)) return@post
                                        MusicSourceRouter.updateUserSpotifyBearer(bearer)
                                        if (!spTokenFetched) {
                                            spTokenFetched = true
                                            statusText = "Вход в Spotify выполнен! Загружаем Любимые треки..."
                                            scope.launch {
                                                val (plName, lines) = MusicSourceRouter.fetchSpotifyAccountLikes(bearer)
                                                if (lines.isNotEmpty()) {
                                                    detectedTitle = plName
                                                    lines.forEach { ln ->
                                                        if (seenLower.add(ln.lowercase())) collectedLines.add(ln)
                                                    }
                                                    statusText = "Загружено ${collectedLines.size} треков из Spotify ✓"
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onTracksChunk(jsonArrStr: String, pageTitle: String) {
                                try {
                                    val arr = JSONArray(jsonArrStr)
                                    val incoming = ArrayList<String>(arr.length())
                                    for (i in 0 until arr.length()) {
                                        val s = arr.optString(i).trim()
                                        if (s.length >= 2) incoming.add(s)
                                    }
                                    post {
                                        if (pageTitle.isNotBlank() && directTracks.isEmpty()) {
                                            val cleanTitle = pageTitle
                                                .substringBefore(" | ")
                                                .substringBefore(" — ")
                                                .trim()
                                            if (cleanTitle.length in 2..48) {
                                                detectedTitle = "${platform.title} • $cleanTitle"
                                            }
                                        }
                                        incoming.forEach { line ->
                                            if (seenLower.add(line.lowercase())) {
                                                collectedLines.add(line)
                                            }
                                        }
                                    }
                                } catch (_: Exception) {}
                            }
                        }, "ZMusicBridge")

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val u = request?.url?.toString().orEmpty()
                                // Блокируем любые незашифрованные http://, file://, intent:// переходы при авторизации!
                                return !u.startsWith("https://", ignoreCase = true)
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                if (isTrustedTransferUrl(url)) {
                                    view?.evaluateJavascript(hookJs, null)
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (isTrustedTransferUrl(url)) {
                                    checkNativeCookiesAndScan()
                                }
                            }
                        }

                        webViewRef = this
                        loadUrl(platform.loginUrl)
                    }
                }
            )

            // --- Нижняя панель переноса ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF12141E))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (alsoLike) YandexColors.CoralHeart.copy(alpha = 0.22f) else Color(0xFF1D2030),
                    border = BorderStroke(1.dp, if (alsoLike) YandexColors.CoralHeart else Color(0x28FFFFFF)),
                    modifier = Modifier.bounceClick(pressedScale = 0.93f) { alsoLike = !alsoLike }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (alsoLike) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = if (alsoLike) YandexColors.CoralHeart else Color(0xFFD0D6E4),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "В лайки",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Button(
                    enabled = totalFound > 0,
                    onClick = {
                        autoScrollEnabled = false
                        try { CookieManager.getInstance().flush() } catch (_: Exception) {}
                        // Если нативных треков не меньше, чем строк — переносим их 1-в-1 без потерь;
                        // иначе отдаём полный объединённый список (чтобы не потерять 50 строк из-за 2 случайных треков).
                        if (directTracks.isNotEmpty() && directTracks.size >= collectedLines.size) {
                            onTransferDirectTracks(detectedTitle, directTracks.toList(), alsoLike)
                        } else {
                            val mergedLines = LinkedHashSet<String>()
                            collectedLines.forEach { mergedLines.add(it) }
                            directTracks.forEach { tr ->
                                val ln = if (tr.artist.isNotBlank()) "${tr.artist} — ${tr.title}" else tr.title
                                mergedLines.add(ln)
                            }
                            val payload = buildString {
                                append("# ").append(detectedTitle).append('\n')
                                mergedLines.forEach { append(it).append('\n') }
                            }
                            onTransferCollectedLines(detectedTitle, payload, alsoLike)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (totalFound > 0) platform.brandColor else Color(0xFF262A3A),
                        contentColor = if (platform == TransferPlatform.SPOTIFY && totalFound > 0) Color.Black else Color.White,
                        disabledContainerColor = Color(0xFF222534),
                        disabledContentColor = Color(0xFF7D8496)
                    ),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Text(
                        text = if (totalFound == 0) "Войдите в аккаунт выше"
                        else "Перенести ($totalFound треков)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
