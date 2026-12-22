package eu.kanade.tachiyomi.network

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import rx.Observable
import java.io.IOException
import kotlin.coroutines.resumeWithException

fun Call.asObservable(): Observable<Response> = Observable.fromCallable { execute() }

fun Call.asObservableSuccess(): Observable<Response> = Observable.fromCallable {
    val resp = execute()
    if (!resp.isSuccessful) {
        resp.close()
        throw HttpException(resp.code)
    }
    resp
}

suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation {
        runCatching { cancel() }
    }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) {
                cont.resumeWithException(e)
            }
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) {
                cont.resume(response) { _, _, _ ->
                    runCatching { response.close() }
                }
            } else {
                runCatching { response.close() }
            }
        }
    })
}

suspend fun Call.awaitSuccess(): Response {
    val resp = await()
    if (!resp.isSuccessful) {
        resp.close()
        throw HttpException(resp.code)
    }
    return resp
}
