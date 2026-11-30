package com.example.data.remote

import com.example.data.model.SupabaseErrorDto
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

object SupabaseClientFactory {

    val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val okHttpClient: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()
    }

    private fun createRetrofit(): Retrofit {
        val baseUrl = if (SupabaseConfig.isConfigured) {
            "${SupabaseConfig.url}/"
        } else {
            "https://placeholder.supabase.co/"
        }
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
    }

    val authApi: SupabaseAuthApi by lazy {
        createRetrofit().create(SupabaseAuthApi::class.java)
    }

    val restApi: SupabaseRestApi by lazy {
        createRetrofit().create(SupabaseRestApi::class.java)
    }

    fun readRawError(response: Response<*>): String {
        return try {
            response.errorBody()?.string().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun parseBengaliError(response: Response<*>): String {
        return parseBengaliError(response.code(), readRawError(response))
    }

    fun parseBengaliError(statusCode: Int, raw: String): String {
        val parsed = if (raw.isNotBlank()) {
            try {
                moshi.adapter(SupabaseErrorDto::class.java).fromJson(raw)
            } catch (_: Exception) {
                null
            }
        } else null

        val rawCode = (parsed?.errorCode ?: "").trim()
        val rawMsg = (parsed?.msg ?: parsed?.message ?: parsed?.errorDescription ?: parsed?.error ?: raw).trim()
        val msg = "$rawCode $rawMsg".lowercase()
        return when {
            msg.contains("email not confirmed") || msg.contains("email_not_confirmed") ->
                "অ্যাকাউন্ট কনফার্ম করা হয়নি। Supabase → Authentication → Providers → Email থেকে 'Confirm email' বন্ধ করুন অথবা supabase_schema.sql চালান।"
            msg.contains("invalid login credentials") || msg.contains("invalid_grant") ->
                "আইডি/ফোন নম্বর বা পাসওয়ার্ড সঠিক নয়। অনুগ্রহ করে আবার যাচাই করুন।"
            msg.contains("admin_already_exists") ->
                "অ্যাডমিন অ্যাকাউন্ট ইতিমধ্যেই সেট করা আছে। অনুগ্রহ করে অ্যাডমিন আইডি ও পাসওয়ার্ড দিয়ে লগইন করুন।"
            msg.contains("already registered") || msg.contains("already exists") || msg.contains("duplicate") || msg.contains("user_already_exists") ->
                "এই ফোন নম্বর দিয়ে ইতিমধ্যে অ্যাকাউন্ট খোলা আছে। অনুগ্রহ করে লগইন করুন।"
            msg.contains("password") && msg.contains("6") ->
                "পাসওয়ার্ড কমপক্ষে ৬ অক্ষরের হতে হবে।"
            msg.contains("rate_limit") || msg.contains("over_email_send_rate_limit") || statusCode == 429 ->
                "Supabase ইমেইল রেট-লিমিট পূর্ণ হয়েছে। সমাধানের জন্য supabase_schema.sql আবার Run করুন অথবা Authentication → Providers → Email থেকে 'Confirm email' বন্ধ করুন।"
            msg.contains("database error") ->
                "ডাটাবেসে তথ্য সংরক্ষণ করতে সমস্যা হয়েছে। Supabase SQL Editor-এ supabase_schema.sql চালানো আছে কিনা দেখুন।"
            msg.contains("signup_disabled") || msg.contains("signups not allowed") ->
                "Supabase সেটিংসে নতুন অ্যাকাউন্ট খোলা বন্ধ আছে। Email/Phone Auth চালু করুন।"
            msg.contains("phone") && msg.contains("disabled") ->
                "সুপাবেজ সেটিংসে ফোন বা ইমেইল লগইন চালু করুন।"
            msg.contains("jwt") || statusCode == 401 ->
                "সেশনের মেয়াদ শেষ হয়েছে। অনুগ্রহ করে আবার লগইন করুন।"
            statusCode == 403 -> {
                val hint = rawCode.ifBlank { rawMsg.take(60) }
                if (hint.isNotBlank()) {
                    "এই কাজটি করার অনুমতি নেই (403: $hint)। আপনার অ্যাকাউন্ট অনুমোদিত কিনা এবং supabase_schema.sql চালানো আছে কিনা যাচাই করুন।"
                } else {
                    "এই কাজটি করার অনুমতি নেই। আপনার অ্যাকাউন্ট অনুমোদিত কিনা যাচাই করুন।"
                }
            }
            else -> {
                val hint = rawCode.ifBlank { rawMsg.take(60) }
                if (hint.isNotBlank()) {
                    "সার্ভারের সাথে সংযোগ করতে সমস্যা হয়েছে ($statusCode: $hint)।"
                } else {
                    "সার্ভারের সাথে সংযোগ করতে সমস্যা হয়েছে ($statusCode)।"
                }
            }
        }
    }
}
