package com.magicprop.di

import android.content.ContentResolver
import android.content.Context
import com.magicprop.repository.CardRepository
import com.magicprop.repository.CsvExporter
import com.magicprop.repository.MediaStoreWriter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideContentResolver(@ApplicationContext context: Context): ContentResolver {
        return context.contentResolver
    }

    @Provides
    @Singleton
    fun provideMediaStoreWriter(
        @ApplicationContext context: Context,
        contentResolver: ContentResolver
    ): MediaStoreWriter {
        return MediaStoreWriter(context, contentResolver)
    }

    @Provides
    @Singleton
    fun provideCardRepository(
        @ApplicationContext context: Context,
        mediaStoreWriter: MediaStoreWriter
    ): CardRepository {
        return CardRepository(context, mediaStoreWriter)
    }

    @Provides
    @Singleton
    fun provideCsvExporter(
        @ApplicationContext context: Context,
        contentResolver: ContentResolver
    ): CsvExporter {
        return CsvExporter(context, contentResolver)
    }
}
