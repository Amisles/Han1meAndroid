package app.amisles.hanime.data.asr

import app.amisles.hanime.domain.repository.AsrRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal abstract class AsrBindingModule {

    @Binds
    @Singleton
    abstract fun bindAsrRepository(impl: UnavailableAsrRepository): AsrRepository
}
