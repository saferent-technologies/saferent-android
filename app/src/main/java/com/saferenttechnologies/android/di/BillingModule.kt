package com.saferenttechnologies.android.di

import com.saferenttechnologies.android.data.billing.BillingRepositoryImpl
import com.saferenttechnologies.android.data.remote.BillingApi
import com.saferenttechnologies.android.domain.repository.BillingRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import retrofit2.Retrofit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BillingModule {
    @Binds
    @Singleton
    abstract fun bindBillingRepository(impl: BillingRepositoryImpl): BillingRepository

    companion object {
        @Provides
        @Singleton
        fun provideBillingApi(retrofit: Retrofit): BillingApi = retrofit.create(BillingApi::class.java)
    }
}
