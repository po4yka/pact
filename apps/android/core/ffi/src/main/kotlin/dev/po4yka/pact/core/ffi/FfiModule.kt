// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
internal interface FfiModule {
    @Binds @Singleton fun bindPactCore(core: UniffiPactCore): PactCore
}

@Module
@InstallIn(SingletonComponent::class)
internal object FfiDispatcherModule {
    /** The number of calls into the Rust core that can run at the same time. */
    private const val FFI_PARALLELISM = 4

    // This provider is the injection point of the dispatcher: each caller gets it through
    // @FfiDispatcher. The rule asks for this injection, and it cannot see that this function is
    // the provider.
    @Suppress("detekt:InjectDispatcher")
    @Provides
    @Singleton
    @FfiDispatcher
    fun provideFfiDispatcher(): CoroutineDispatcher =
        Dispatchers.IO.limitedParallelism(FFI_PARALLELISM, "pact-ffi")
}
