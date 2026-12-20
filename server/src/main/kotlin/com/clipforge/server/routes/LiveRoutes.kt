package com.clipforge.server.routes

import com.clipforge.server.engine.LiveBoard
import com.clipforge.server.plugins.JWT_AUTH
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.response.cacheControl
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

/** `GET /api/v1/jobs/{id}/live/link`: a link to watch the edit in a browser, without logging in. */
@Serializable
data class LiveLinkDto(val path: String, val expiresAt: String)

private const val NO_LIVE = "There's no live view for this edit: it finished a while ago, or the server was restarted."

/**
 * Watching an edit while the server works on it.
 *
 * | Method and path                  | Does                                                     |
 * |----------------------------------|----------------------------------------------------------|
 * | GET /api/v1/jobs/{id}/live       | the step, progress, latest picture's boxes, what's seen, bad shots, plan, log |
 * | GET /api/v1/jobs/{id}/live/frame | the latest picture looked at (JPEG, at most 480 px)      |
 * | GET /api/v1/jobs/{id}/live/link  | a 2-hour link to watch it in a browser                   |
 */
fun Route.liveRoutes(board: LiveBoard) {
    authenticate(JWT_AUTH) {
        get("/jobs/{id}/live") {
            val state = board.get(call.uid(), call.parameters["id"]!!)
                ?: return@get call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.JOB_NOT_FOUND, NO_LIVE))
            call.response.cacheControl(CacheControl.NoStore(null))
            call.respond(HttpStatusCode.OK, state.snapshot())
        }
        get("/jobs/{id}/live/frame") {
            val jpeg = board.get(call.uid(), call.parameters["id"]!!)?.frameJpeg()
                ?: return@get call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.JOB_NOT_FOUND, "No picture yet."))
            call.response.cacheControl(CacheControl.NoStore(null))
            call.respondBytes(jpeg, ContentType.Image.JPEG)
        }
        get("/jobs/{id}/live/link") {
            val (path, expires) = board.link(call.uid(), call.parameters["id"]!!)
                ?: return@get call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.JOB_NOT_FOUND, NO_LIVE))
            call.respond(HttpStatusCode.OK, LiveLinkDto(path, expires.toString()))
        }
    }
}

/** The browser page: `/live/{jobId}?t=…` (the token from `/live/link` is the permission). */
fun Route.liveWebRoutes(board: LiveBoard) {
    get("/live/{id}") {
        val id = call.parameters["id"]!!
        if (board.forToken(id, call.request.queryParameters["t"]) == null) {
            return@get call.respondText("<h3 style='font-family:sans-serif'>This live link has expired or is wrong.</h3>", ContentType.Text.Html, HttpStatusCode.Forbidden)
        }
        call.response.cacheControl(CacheControl.NoStore(null))
        call.respondText(LIVE_PAGE, ContentType.Text.Html)
    }
    get("/live/{id}/state") {
        val state = board.forToken(call.parameters["id"]!!, call.request.queryParameters["t"])
            ?: return@get call.respond(HttpStatusCode.Forbidden, ApiError(ErrorCodes.JOB_NOT_FOUND, NO_LIVE))
        call.response.cacheControl(CacheControl.NoStore(null))
        call.respond(HttpStatusCode.OK, state.snapshot())
    }
    get("/live/{id}/frame") {
        val jpeg = board.forToken(call.parameters["id"]!!, call.request.queryParameters["t"])?.frameJpeg()
            ?: return@get call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.JOB_NOT_FOUND, "No picture yet."))
        call.response.cacheControl(CacheControl.NoStore(null))
        call.respondBytes(jpeg, ContentType.Image.JPEG)
    }
}

/** One self-contained page: asks for the state every second and draws it. */
private val LIVE_PAGE = """
<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Clipforge · live edit</title>
<style>
  :root { --bg:#0B0B12; --surface:#171722; --border:#34344A; --text:#F5F5FA; --muted:#9E9EB8; --purple:#7C5CFF; --green:#3DD68C; --red:#E5484D; --orange:#FFA94D; --cyan:#4DC3FF; }
  * { box-sizing:border-box }
  body { margin:0; background:var(--bg); color:var(--text); font:14px/1.45 Inter,system-ui,sans-serif; }
  header { padding:16px 24px; display:flex; gap:16px; align-items:baseline; flex-wrap:wrap }
  header b { color:var(--purple); letter-spacing:.06em; font-size:12px }
  #status { color:var(--muted) }
  main { display:grid; grid-template-columns:minmax(260px,420px) 1fr; gap:16px; padding:0 24px 24px }
  @media (max-width: 860px) { main { grid-template-columns:1fr } }
  .card { background:var(--surface); border:1px solid var(--border); border-radius:14px; padding:14px }
  .label { color:var(--muted); font-size:11px; font-weight:700; letter-spacing:.06em; text-transform:uppercase; margin-bottom:8px }
  #frame { width:100%; display:block; border-radius:10px; background:#000 }
  .bar { height:8px; background:#22222F; border-radius:4px; overflow:hidden } .bar i { display:block; height:100%; background:var(--purple); width:0 }
  .chips span { display:inline-block; margin:0 6px 6px 0; padding:3px 10px; border-radius:99px; background:#222232; border:1px solid var(--border) }
  .right { display:grid; gap:16px; align-content:start }
  #timeline { width:100%; height:130px; display:block }
  #log div { color:var(--muted); font-family:ui-monospace,Menlo,monospace; font-size:12px; padding:2px 0 }
  #log div:last-child { color:var(--text) }
  .row { display:flex; justify-content:space-between; gap:12px; padding:3px 0 } .row span:first-child { color:var(--muted) }
  .warn { color:var(--orange) } .ok { color:var(--green) } .bad { color:var(--red) }
</style></head>
<body>
<header><b>CLIPFORGE SERVER · LIVE EDIT</b><span id="status">connecting…</span></header>
<main>
  <section class="card">
    <div class="label">What the server is looking at</div>
    <canvas id="frame" width="405" height="720"></canvas>
    <div class="row"><span>Moment</span><span id="at">–</span></div>
    <div class="row"><span>Brightness</span><span id="light">–</span></div>
    <div class="row"><span>Picture</span><span id="turn">–</span></div>
  </section>
  <section class="right">
    <div class="card">
      <div class="label">Progress</div>
      <div class="row"><span id="step">–</span><span id="pct">0%</span></div>
      <div class="bar"><i id="barfill"></i></div>
      <div class="row"><span>Video type</span><span id="kind">–</span></div>
      <div class="row"><span>Understood</span><span id="understood">–</span></div>
      <div class="row"><span>Now</span><span id="rendering">–</span></div>
    </div>
    <div class="card"><div class="label">Seen so far · <span id="pieces">0</span> pictures</div><div class="chips" id="seen"></div></div>
    <div class="card"><div class="label">Timeline: seen, bad shots, plan</div><canvas id="timeline" width="900" height="130"></canvas></div>
    <div class="card"><div class="label">Log</div><div id="log"></div></div>
  </section>
</main>
<script>
const id = location.pathname.split('/').pop();
const t = new URLSearchParams(location.search).get('t');
const q = 't=' + encodeURIComponent(t);
const $ = s => document.getElementById(s);
const clock = s => { s = Math.max(0, Math.floor(s)); return Math.floor(s/60) + ':' + String(s%60).padStart(2,'0'); };
const colors = { person:'#4DC3FF', car:'#FFE04D', motorcycle:'#E5484D', bicycle:'#E5484D', truck:'#FFA94D', bus:'#FFA94D' };
const shortColors = ['#3DD68C','#4DC3FF','#FFA94D','#E86BFF','#FFE04D','#7C5CFF'];
let version = -1, img = new Image(), last = null;
img.onload = () => draw();
function draw() {
  const c = $('frame'), g = c.getContext('2d');
  if (!img.naturalWidth) return;
  c.width = img.naturalWidth; c.height = img.naturalHeight;
  g.drawImage(img, 0, 0);
  for (const b of (last && last.boxes) || []) {
    const col = colors[b.label] || '#B9B9FF';
    g.strokeStyle = col; g.lineWidth = 2;
    g.strokeRect(b.x1*c.width, b.y1*c.height, (b.x2-b.x1)*c.width, (b.y2-b.y1)*c.height);
    const txt = b.label + ' ' + b.confidence.toFixed(2);
    g.font = 'bold 11px sans-serif'; const w = g.measureText(txt).width + 6;
    g.fillStyle = col; g.fillRect(b.x1*c.width, b.y1*c.height - 14, w, 14);
    g.fillStyle = '#0B0B12'; g.fillText(txt, b.x1*c.width + 3, b.y1*c.height - 3);
  }
}
function timeline(s) {
  const c = $('timeline'), g = c.getContext('2d'); const W = c.width = c.clientWidth * devicePixelRatio, H = c.height = 130 * devicePixelRatio;
  g.scale(devicePixelRatio, devicePixelRatio); const w = c.clientWidth, dur = s.footageSeconds || 1;
  const x = v => 80 + (v/dur) * (w - 90); g.clearRect(0,0,w,130);
  const lanes = ['bad shots','plan','shorts'];
  lanes.forEach((name, i) => { const y = 10 + i*36; g.fillStyle = '#9E9EB8'; g.font = 'bold 11px sans-serif'; g.fillText(name.toUpperCase(), 0, y+14); g.fillStyle = '#22222F'; g.fillRect(80, y, w-90, 20); });
  for (const b of s.badShots) { g.fillStyle = '#FFA94D'; g.fillRect(x(b.start), 10, Math.max(2, x(b.end)-x(b.start)), 20); }
  for (const k of s.kept) { g.fillStyle = '#3DD68C'; g.fillRect(x(k.start), 46, Math.max(2, x(k.end)-x(k.start)), 20); }
  for (const k of s.cut) { g.fillStyle = '#E5484D99'; g.fillRect(x(k.start), 46, Math.max(2, x(k.end)-x(k.start)), 20); }
  s.shorts.forEach((k, i) => { g.fillStyle = shortColors[i % shortColors.length]; g.fillRect(x(k.start), 82, Math.max(3, x(k.end)-x(k.start)), 20); g.fillStyle = '#0B0B12'; g.fillText(String(i+1), x(k.start)+3, 96); });
  if (s.frameAt != null) { g.strokeStyle = '#F5F5FA'; g.lineWidth = 2; g.beginPath(); g.moveTo(x(s.frameAt), 4); g.lineTo(x(s.frameAt), 108); g.stroke(); }
  g.fillStyle = '#9E9EB8'; g.font = '11px sans-serif'; g.fillText('0:00', 80, 124); g.fillText(clock(dur), w - 40, 124);
}
async function tick() {
  try {
    const r = await fetch('/live/' + id + '/state?' + q, { cache: 'no-store' });
    if (!r.ok) { $('status').textContent = 'The live view has ended.'; return; }
    const s = await r.json(); last = s;
    $('status').textContent = s.finished ? (s.error ? 'Failed: ' + s.error : 'Done') : 'Working · updates every second';
    $('status').className = s.finished ? (s.error ? 'bad' : 'ok') : '';
    $('step').textContent = s.step; $('pct').textContent = s.progress + '%'; $('barfill').style.width = s.progress + '%';
    $('kind').textContent = s.kind || '–'; $('understood').textContent = s.understood || '–'; $('rendering').textContent = s.rendering || '–';
    $('at').textContent = s.frameAt == null ? '–' : clock(s.frameAt) + ' of ' + clock(s.footageSeconds);
    $('light').textContent = s.brightness == null ? '–' : s.brightness.toFixed(2);
    $('turn').textContent = s.sideways ? 'turned sideways (shown upright)' : 'upright'; $('turn').className = s.sideways ? 'warn' : '';
    $('pieces').textContent = s.piecesLooked;
    $('seen').replaceChildren(...s.seen.map(x => { const e = document.createElement('span'); e.textContent = x.label + ' · ' + clock(x.seconds); return e; }));
    $('log').replaceChildren(...s.log.map(l => { const e = document.createElement('div'); e.textContent = l; return e; }));
    timeline(s);
    if (s.frameVersion !== version && s.frameVersion > 0) { version = s.frameVersion; img.src = '/live/' + id + '/frame?' + q + '&v=' + version; } else draw();
    if (!s.finished) setTimeout(tick, 1000);
  } catch (e) { $('status').textContent = 'Reconnecting…'; setTimeout(tick, 2000); }
}
tick();
</script>
</body></html>
""".trimIndent()
