// SPDX-License-Identifier: GPL-3.0-only
package dev.parallax.app.account

import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.BufferedSink
import java.util.concurrent.TimeUnit

// Allow OkHttp to try alternate addresses while connecting. Keep credentials on their
// configured origin. A slow/unreachable route must not leave sign-in waiting indefinitely.
internal fun accountHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .retryOnConnectionFailure(true)
    .followRedirects(false)
    .connectTimeout(8, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS)
    .callTimeout(45, TimeUnit.SECONDS)
    .build()

// One-shot prevents automatic replay after a write, including a lost response.
// Record even a partial write as uncertain delivery before touching the sink.
internal fun RequestBody.oneShot(onStart: () -> Unit = {}): RequestBody = object : RequestBody() {
    override fun isOneShot() = true
    override fun contentType() = this@oneShot.contentType()
    override fun contentLength() = this@oneShot.contentLength()
    override fun writeTo(sink: BufferedSink) {
        onStart()
        this@oneShot.writeTo(sink)
    }
}
