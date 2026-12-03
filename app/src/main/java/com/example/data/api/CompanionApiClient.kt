package com.example.data.api

import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

object CompanionApiClient {

    @Volatile
    private var serviceInstance: CompanionApiService? = null

    fun getService(): CompanionApiService {
        return serviceInstance ?: synchronized(this) {
            serviceInstance ?: buildService().also { serviceInstance = it }
        }
    }

    private fun buildService(): CompanionApiService {
        // Never log request bodies or tokens in production to protect pairing credentials and SMS text.
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        return Retrofit.Builder()
            .baseUrl(CompanionApiService.BASE_URL)
            .client(okHttpClient)
            .build()
            .create(CompanionApiService::class.java)
    }
}
