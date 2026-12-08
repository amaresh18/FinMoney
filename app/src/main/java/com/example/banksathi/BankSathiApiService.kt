package com.example.banksathi

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Url
import java.util.concurrent.TimeUnit

/**
 * Retrofit contract for BankSathi Enterprise B2B REST API (`https://leadapi.banksathi.com/api/b2b/`).
 * Uses raw ResponseBody so the repository can resiliently parse heterogeneous BankSathi JSON envelopes
 * across Credit Cards, Loans, Bank Accounts, Insurance, Investments, Demat, and Business Loans.
 */
interface BankSathiApiService {

    @GET
    suspend fun getByPath(@Url relativePath: String): Response<ResponseBody>

    @GET("productByCategory")
    suspend fun getProductsByCategory(
        @Query("category_id") categoryId: String
    ): Response<ResponseBody>

    @GET("eligibleProductList")
    suspend fun getEligibleProducts(
        @Query("category_id") categoryId: String,
        @Query("customer_id") customerId: String? = null
    ): Response<ResponseBody>

    @GET("ccDetails")
    suspend fun getCreditCardProductDetails(
        @Query("product_id") productId: String
    ): Response<ResponseBody>

    @GET("productDetails")
    suspend fun getDirectProductDetails(
        @Query("product_id") productId: String
    ): Response<ResponseBody>

    @GET("checkCustomerExists")
    suspend fun checkCustomerExists(
        @Query("mobile_no") mobileNo: String,
        @Query("category_id") categoryId: String,
        @Query("pan") pan: String? = null
    ): Response<ResponseBody>

    @POST("customer")
    suspend fun createOrUpdateCustomer(
        @Body body: RequestBody
    ): Response<ResponseBody>

    @POST("lead")
    suspend fun createLead(
        @Body body: RequestBody
    ): Response<ResponseBody>

    @GET("leadStatus")
    suspend fun getLeadStatus(
        @Query("lead_code") leadCode: String
    ): Response<ResponseBody>

    companion object {
        fun create(config: BankSathiConfig, customOkHttpClient: OkHttpClient? = null): BankSathiApiService {
            val authInterceptor = Interceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("x-api-key", config.apiKey.trim())
                    .header("iv", config.ivKey.trim())
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .build()
                chain.proceed(request)
            }

            val builder = customOkHttpClient?.newBuilder() ?: OkHttpClient.Builder()
            builder.interceptors().add(0, authInterceptor)
            val client = builder
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()

            return Retrofit.Builder()
                .baseUrl(config.normalizedBaseUrl)
                .client(client)
                .build()
                .create(BankSathiApiService::class.java)
        }
    }
}
