package app.amisles.hanime.data.di

import app.amisles.hanime.data.modelpack.ModelDownloadManager
import app.amisles.hanime.data.translation.VideoTranslationManager
import app.amisles.hanime.domain.repository.ModelRepository
import app.amisles.hanime.domain.repository.VideoTranslationRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal abstract class TranslationModule {

    @Binds
    @Singleton
    abstract fun bindModelRepository(impl: ModelDownloadManager): ModelRepository

    @Binds
    @Singleton
    abstract fun bindVideoTranslationRepository(impl: VideoTranslationManager): VideoTranslationRepository
}
