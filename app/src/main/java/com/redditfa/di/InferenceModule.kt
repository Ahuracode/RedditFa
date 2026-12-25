package com.redditfa.di

import com.redditfa.core.translation.TranslationEngine
import com.redditfa.core.translation.TranslationEngineImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceModule {

    @Binds
    @Singleton
    abstract fun bindTranslationEngine(impl: TranslationEngineImpl): TranslationEngine
}
