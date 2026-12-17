package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.CaptionMode
import com.clipforge.app.domain.model.CaptionPosition
import com.clipforge.app.domain.model.MusicMood
import com.clipforge.app.domain.model.OverlayPreset
import com.clipforge.app.domain.model.PlanTier
import com.clipforge.app.domain.model.TextOverlay
import com.clipforge.app.domain.model.VideoQuality
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Editor's and profile's JSON, against fake server replies (same shapes as the server sends). */
class StudioApiTest {
    private val sessions = InMemorySessionStore(StoredSession("access-1", "usr_1", "Asha", "asha@clipforge.ai", "refresh-1"))
    private val requests = mutableListOf<HttpRequestData>()

    private fun client(body: (HttpRequestData) -> String) = HttpClientFactory.create(
        baseUrl = "http://test.local:8080",
        engine = MockEngine { request ->
            requests += request
            respond(body(request), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        },
        accessToken = { sessions.load()?.accessToken },
    )

    private val timelineJson = """
        {"projectId":"prj_1","versionId":"job_1","aspectRatio":"portrait","sourceSeconds":60.0,"outputSeconds":14.0,
         "waveform":[0.1,0.5],"waveformStep":0.5,"filmstripUrl":"/api/v1/storage/filmstrip?sig=1","filmstripFrames":24,
         "sourceUrl":"https://cdn.test/src","editUrl":"/api/v1/storage/edit?sig=2","burnedCaptions":true,
         "timeline":{"clips":[{"start":2.0,"end":6.0,"speed":0.5,"zoom":1.2,"flash":false}],"captionStyle":"bold",
           "captionLook":{"font":"Impact","color":"#FF0000","highlight":"#FFFF00","size":1.2,"position":"top"},
           "captionEdits":[{"start":3.0,"end":4.0,"text":"hi"}],
           "overlays":[{"text":"SUBSCRIBE","start":1.0,"end":3.0,"preset":"lower_third"}],
           "music":{"mood":"chill","volume":0.4,"start":2.0}},
         "captions":[{"start":3.0,"end":4.0,"text":"hi"}],"expiresAt":"x","newServerField":1}
    """.trimIndent()

    @Test fun theTimelineIsReadAndSentBackUnchanged() = runTest {
        val sessionsClient = client { r -> if (r.method == HttpMethod.Post) """{"id":"job_9","projectId":"prj_1","status":"queued","stage":"queued","progress":0}""" else timelineJson }
        val api = StudioApi(sessionsClient, TokenRefresher(sessionsClient, sessions), "http://test.local:8080")
        val studio = api.timeline("prj_1").toDomain()
        assertEquals("http://test.local:8080/api/v1/storage/edit?sig=2", studio.editUrl) // made absolute
        assertEquals("https://cdn.test/src", studio.sourceUrl)
        val t = studio.timeline
        assertEquals(0.5, t.clips.single().speed)
        assertEquals(CaptionMode.Bold, t.captionMode)
        assertEquals(CaptionPosition.Top, t.captionLook.position)
        assertEquals(OverlayPreset.LowerThird, t.overlays.single().preset)
        assertEquals(MusicMood.Chill, t.music.mood)
        assertEquals(8.0, t.outputSeconds)

        val changed = t.copy(overlays = t.overlays + TextOverlay("Hey", 0.0, 1.0, OverlayPreset.Arrow))
        assertEquals("job_9", api.manual("prj_1", changed.toDto()).id)
        val sent = Json.decodeFromString<EditTimelineDto>(requests.last().body.toByteArray().decodeToString())
        assertEquals(listOf("lower_third", "arrow"), sent.overlays.map { it.preset })
        assertEquals("top", sent.captionLook.position)
        assertEquals(changed, sent.toDomain())
    }

    @Test fun theProfileAndSettingsAreMapped() = runTest {
        val body = """
            {"user":{"id":"usr_1","name":"Asha","email":"asha@clipforge.ai"},"emailVerified":false,"avatarUrl":"/api/v1/storage/a?sig=3",
             "plan":"pro","planLabel":"Pro","minutesUsed":10,"minutesTotal":1500,"storageBytes":1000,"storageFiles":2,"storageLimitGb":200,
             "googleLinked":true,"settings":{"emailNotifications":false,"defaultQuality":"uhd","defaultFps":60,"captionStyle":"classic","captionLanguage":"hi","onboardingDone":true}}
        """.trimIndent()
        val c = client { body }
        val profile = ProfileApi(c, TokenRefresher(c, sessions), "http://test.local:8080").profile().toDomain()
        assertEquals(PlanTier.Pro, profile.plan)
        assertEquals("http://test.local:8080/api/v1/storage/a?sig=3", profile.avatarUrl)
        assertEquals(VideoQuality.UltraHD, profile.settings.defaultQuality)
        assertEquals(CaptionMode.Classic, profile.settings.captionMode)
        assertEquals("hi", profile.settings.captionLanguage)
        assertTrue(profile.googleLinked)
        // And back: the server's words.
        val dto = profile.settings.toDto()
        assertEquals("uhd", dto.defaultQuality)
        assertEquals(60, dto.defaultFps)
    }
}
