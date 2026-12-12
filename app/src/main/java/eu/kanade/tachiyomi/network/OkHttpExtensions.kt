package eu.kanade.tachiyomi.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Response
import rx.Observable

fun Call.asObservable(): Observable<Response> = Observable.fromCallable { execute() }

fun Call.asObservableSuccess(): Observable<Response> = Observable.fromCallable {
    val resp = execute()
    if (!resp.isSuccessful) {
        resp.close()
        throw HttpException(resp.code)
    }
    resp
}

suspend fun Call.await(): Response = withContext(Dispatchers.IO) { execute() }

suspend fun Call.awaitSuccess(): Response = withContext(Dispatchers.IO) {
    val resp = execute()
    if (!resp.isSuccessful) {
        resp.close()
        throw HttpException(resp.code)
    }
    resp
}
