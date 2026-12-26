package com.mutesee.core.source

import com.mutesee.core.source.http.HttpRequest
import com.mutesee.core.source.http.HttpResponse
import com.mutesee.core.source.http.HttpTransport
import java.util.concurrent.CopyOnWriteArrayList

class FakeTransport(
    private val handler: (HttpRequest) -> HttpResponse,
) : HttpTransport {
    val requests = CopyOnWriteArrayList<HttpRequest>()
    private val lock = Any()
    private var active = 0
    var maxActive = 0
        private set

    override fun execute(request: HttpRequest): HttpResponse {
        synchronized(lock) {
            active++
            if (active > maxActive) maxActive = active
        }
        requests += request
        try {
            return handler(request)
        } finally {
            synchronized(lock) { active-- }
        }
    }
}

fun jsonResponse(body: String, status: Int = 200) = HttpResponse(status, body)
