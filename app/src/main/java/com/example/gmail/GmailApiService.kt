package com.example.gmail

import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

/**
 * Official Gmail REST API v1 client (read-only scope: https://www.googleapis.com/auth/gmail.readonly).
 * Uses raw [ResponseBody] parsed with Gson [com.google.gson.JsonParser] for zero extra converter overhead.
 */
interface GmailApiService {

    @GET("gmail/v1/users/me/profile")
    suspend fun getProfile(
        @Header("Authorization") authorization: String
    ): Response<ResponseBody>

    @GET("gmail/v1/users/me/messages")
    suspend fun listMessages(
        @Header("Authorization") authorization: String,
        @Query("q") query: String,
        @Query("maxResults") maxResults: Int = 30
    ): Response<ResponseBody>

    @GET("gmail/v1/users/me/messages/{id}")
    suspend fun getMessage(
        @Header("Authorization") authorization: String,
        @Path("id") messageId: String,
        @Query("format") format: String = "full"
    ): Response<ResponseBody>

    companion object {
        const val GMAIL_BASE_URL = "https://gmail.googleapis.com/"
        const val SCOPE_GMAIL_READONLY = "https://www.googleapis.com/auth/gmail.readonly"

        fun create(
            baseUrl: String = GMAIL_BASE_URL,
            okHttpClient: OkHttpClient? = null
        ): GmailApiService {
            val client = okHttpClient ?: OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()

            return Retrofit.Builder()
                .baseUrl(if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/")
                .client(client)
                .build()
                .create(GmailApiService::class.java)
        }
    }
}
