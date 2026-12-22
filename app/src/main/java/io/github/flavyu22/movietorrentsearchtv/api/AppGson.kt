package io.github.flavyu22.movietorrentsearchtv.api

import com.google.gson.Gson

/**
 * Process-wide [Gson] instance.
 *
 * Gson builds and caches a reflective type adapter per class *per instance*. Retrofit and the
 * catalogue persistence in `MovieViewModel` both (de)serialize [io.github.flavyu22.movietorrentsearchtv.model.Movie]
 * graphs, so separate instances each paid that reflection warm-up on cold start. A default
 * [Gson] is immutable and thread-safe, so one shared instance is behaviourally identical.
 */
object AppGson {
    val instance: Gson by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { Gson() }
}
