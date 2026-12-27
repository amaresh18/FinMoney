package com.example.merchant247

import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

/**
 * Retrofit contract matching every endpoint in the Merchant247 External APIs OpenAPI 3.1.2 specification
 * for the 4 assigned partner services (BBPS, High Commission BBPS / Offline BBPS, Mobile Recharge, CIBIL Report),
 * plus Authentication and Wallet Balance.
 *
 * Uses raw RequestBody / ResponseBody so payloads adhere strictly to OpenAPI JSON shapes
 * (e.g., JSON object `{}` for BBPS `params`, JSON array `[]` for Offline BBPS `customer_params`,
 * omitting `customer_pan` when amount <= 50,000, and resiliently parsing stringified or object `data` nodes).
 */
interface Merchant247ApiService {

    // --- Authentication & Wallet ---

    @POST("authenticate")
    suspend fun authenticate(
        @Body body: RequestBody
    ): Response<ResponseBody>

    @GET("wallet/balance")
    suspend fun getWalletBalance(
        @Header("Authorization") authorization: String
    ): Response<ResponseBody>

    @POST("wallet/upi/initiate")
    suspend fun initiateWalletUpiTopUp(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @POST("wallet/upi/confirm")
    suspend fun confirmWalletUpiTopUp(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @GET("wallet/upi/status/{orderId}")
    suspend fun getWalletUpiStatus(
        @Header("Authorization") authorization: String,
        @Path("orderId") orderId: String
    ): Response<ResponseBody>

    // --- Service 1: Mobile Recharge ---

    @GET("mobile-recharge/operators")
    suspend fun getMobileOperators(
        @Header("Authorization") authorization: String
    ): Response<ResponseBody>

    @POST("mobile-recharge/plans")
    suspend fun getMobilePlans(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @POST("mobile-recharge/payment")
    suspend fun payMobileRecharge(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @POST("mobile-recharge/status")
    suspend fun getMobileRechargeStatus(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    // --- Service 2: BBPS (NPCI Online BBPS) ---

    @GET("bbps/categories")
    suspend fun getBbpsCategories(
        @Header("Authorization") authorization: String
    ): Response<ResponseBody>

    @GET("bbps/billers")
    suspend fun getBbpsBillers(
        @Header("Authorization") authorization: String,
        @Query("category_id") categoryId: Int? = null,
        @Query("search") search: String? = null,
        @Query("per_page") perPage: Int? = 100,
        @Query("cursor") cursor: String? = null
    ): Response<ResponseBody>

    @GET("bbps/billers/info")
    suspend fun getBbpsBillerInfo(
        @Header("Authorization") authorization: String,
        @Query("biller_id") billerId: String
    ): Response<ResponseBody>

    @POST("bbps/bill/fetch")
    suspend fun fetchBbpsBill(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @POST("bbps/bill/pay")
    suspend fun payBbpsBill(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @GET("bbps/transactions")
    suspend fun getBbpsTransactions(
        @Header("Authorization") authorization: String,
        @Query("search") search: String? = null,
        @Query("per_page") perPage: Int? = 25,
        @Query("cursor") cursor: String? = null
    ): Response<ResponseBody>

    // --- Service 3: High Commission BBPS (Offline BBPS) ---

    @GET("offline-bbps/categories")
    suspend fun getOfflineBbpsCategories(
        @Header("Authorization") authorization: String
    ): Response<ResponseBody>

    @GET("offline-bbps/providers")
    suspend fun getOfflineBbpsProviders(
        @Header("Authorization") authorization: String,
        @Query("category_id") categoryId: Int? = null,
        @Query("search") search: String? = null,
        @Query("per_page") perPage: Int? = 50,
        @Query("cursor") cursor: String? = null
    ): Response<ResponseBody>

    @GET("offline-bbps/providers/params")
    suspend fun getOfflineBbpsProviderParams(
        @Header("Authorization") authorization: String,
        @Query("provider_id") providerId: Int
    ): Response<ResponseBody>

    @POST("offline-bbps/bill/fetch")
    suspend fun fetchOfflineBbpsBill(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @POST("offline-bbps/bill/pay")
    suspend fun payOfflineBbpsBill(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @POST("offline-bbps/bill/status")
    suspend fun getOfflineBbpsBillStatus(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @GET("offline-bbps/transactions")
    suspend fun getOfflineBbpsTransactions(
        @Header("Authorization") authorization: String,
        @Query("search") search: String? = null,
        @Query("per_page") perPage: Int? = 25,
        @Query("cursor") cursor: String? = null
    ): Response<ResponseBody>

    // --- Service 4: CIBIL Report ---

    @GET("cibil/quote")
    suspend fun getCibilQuote(
        @Header("Authorization") authorization: String
    ): Response<ResponseBody>

    @POST("cibil/fetch")
    suspend fun fetchCibilReport(
        @Header("Authorization") authorization: String,
        @Header("Idempotency-Key") idempotencyKey: String?,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @POST("cibil/status")
    suspend fun getCibilStatus(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    companion object {
        fun create(
            config: Merchant247Config,
            customOkHttpClient: OkHttpClient? = null
        ): Merchant247ApiService {
            val baseBuilder = customOkHttpClient?.newBuilder() ?: OkHttpClient.Builder()
            val client = baseBuilder
                .addInterceptor { chain ->
                    val request = chain.request().newBuilder()
                        .header("Accept", "application/json")
                        .build()
                    chain.proceed(request)
                }
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(35, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .build()

            return Retrofit.Builder()
                .baseUrl(config.normalizedBaseUrl)
                .client(client)
                .build()
                .create(Merchant247ApiService::class.java)
        }
    }
}
