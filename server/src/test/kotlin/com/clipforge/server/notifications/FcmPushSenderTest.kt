package com.clipforge.server.notifications

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class FcmPushSenderTest {
    @Test
    fun `the request carries the notification, the data and the Android channel`() {
        val body = FcmPushSender.body("tok", PushMessage("Your edit is ready", "Ranked game", mapOf("projectId" to "prj_1")))
        val message = body["message"]!!.jsonObject
        assertEquals("tok", message["token"]!!.jsonPrimitive.content)
        assertEquals("Your edit is ready", message["notification"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals("prj_1", message["data"]!!.jsonObject["projectId"]!!.jsonPrimitive.content)
        val android = message["android"]!!.jsonObject["notification"]!!.jsonObject
        assertEquals("edits", android["channel_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun `Firebase answers are read`() {
        assertEquals(PushResult.Sent, FcmPushSender.resultOf(200, """{"name":"projects/p/messages/1"}"""))
        val unregistered = """{"error":{"code":404,"message":"Requested entity was not found.","status":"NOT_FOUND",
            "details":[{"@type":"type.googleapis.com/google.firebase.fcm.v1.FcmError","errorCode":"UNREGISTERED"}]}}"""
        assertEquals(PushResult.TokenGone, FcmPushSender.resultOf(404, unregistered))
        val badToken = """{"error":{"code":400,"message":"The registration token is not a valid FCM registration token","status":"INVALID_ARGUMENT",
            "details":[{"@type":"type.googleapis.com/google.firebase.fcm.v1.FcmError","errorCode":"INVALID_ARGUMENT"}]}}"""
        assertEquals(PushResult.TokenGone, FcmPushSender.resultOf(400, badToken))
        assertEquals(PushResult.Failed, FcmPushSender.resultOf(503, "unavailable"))
        assertEquals(PushResult.Failed, FcmPushSender.resultOf(401, """{"error":{"code":401,"message":"auth","status":"UNAUTHENTICATED"}}"""))
    }
}
