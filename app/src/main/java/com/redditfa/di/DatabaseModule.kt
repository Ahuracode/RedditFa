package com.redditfa.di

import android.content.Context
import com.redditfa.core.database.TranslationDao
import com.redditfa.core.database.TranslationDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideTranslationDatabase(@ApplicationContext context: Context): TranslationDatabase =
        TranslationDatabase.getInstance(context)

    @Provides
    fun provideTranslationDao(database: TranslationDatabase): TranslationDao =
        database.translationDao()
}
