package com.example.data.api

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.POST

interface CompanionApiService {

    @FormUrlEncoded
    @POST("checkout/device-app.php")
    suspend fun login(
        @Field("action-companion") action: String = ACTION_LOGIN,
        @Field("onetimepassword") pairingCode: String,
        @Field("name") deviceName: String,
        @Field("model") model: String,
        @Field("android_level") androidLevel: String,
        @Field("app_version") appVersion: String,
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("checkout/device-app.php")
    suspend fun fetchSenders(
        @Field("action-companion") action: String = ACTION_SENDERS,
        @Field("token") token: String,
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("checkout/device-app.php")
    suspend fun transmitBulk(
        @Field("action-companion") action: String = ACTION_TRANSMIT_BULK,
        @Field("token") token: String,
        @Field("sms_list") smsListJson: String,
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("checkout/device-app.php")
    suspend fun accountInformation(
        @Field("action-companion") action: String = ACTION_ACCOUNT_INFO,
        @Field("token") token: String,
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("checkout/device-app.php")
    suspend fun deleteSmsData(
        @Field("action-companion") action: String = ACTION_DELETE_SMS,
        @Field("token") token: String,
        @Field("stored") stored: String? = null,
        @Field("used") used: String? = null,
        @Field("error") error: String? = null,
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("checkout/device-app.php")
    suspend fun ticketList(
        @Field("action-companion") action: String = ACTION_TICKET_LIST,
        @Field("token") token: String,
        @Field("status") status: String = "all",
        @Field("event_id") eventId: Long? = null,
        @Field("limit") limit: Int = 100,
        @Field("offset") offset: Int = 0,
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("checkout/device-app.php")
    suspend fun ticketReview(
        @Field("action-companion") action: String = ACTION_TICKET_REVIEW,
        @Field("token") token: String,
        @Field("ticket_id") ticketId: Long,
        @Field("decision") decision: String,
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("checkout/device-app.php")
    suspend fun ticketUpdates(
        @Field("action-companion") action: String = ACTION_TICKET_UPDATES,
        @Field("token") token: String,
        @Field("since_id") sinceId: Long,
    ): Response<ResponseBody>

    companion object {
        const val BASE_URL = "https://amarevents.zone.id/"
        const val ACTION_LOGIN = "login"
        const val ACTION_SENDERS = "sms-transmit-sender"
        const val ACTION_TRANSMIT_BULK = "sms-transmit-bulk"
        const val ACTION_ACCOUNT_INFO = "account-information"
        const val ACTION_DELETE_SMS = "delete-sms-data"
        const val ACTION_TICKET_LIST = "ticket-list"
        const val ACTION_TICKET_REVIEW = "ticket-review"
        const val ACTION_TICKET_UPDATES = "ticket-updates"
        const val MAX_BULK_BATCH_SIZE = 500
    }
}
