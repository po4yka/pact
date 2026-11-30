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
internal abstract class FfiModule {
    @Binds @Singleton abstract fun bindPactCore(core: UniffiPactCore): PactCore

    companion object {
        /** The number of calls into the Rust core that can run at the same time. */
        private const val FFI_PARALLELISM = 4

        @Provides
        @Singleton
        @FfiDispatcher
        fun provideFfiDispatcher(): CoroutineDispatcher =
            Dispatchers.IO.limitedParallelism(FFI_PARALLELISM, "pact-ffi")
    }
}
