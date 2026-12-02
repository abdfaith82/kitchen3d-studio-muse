package com.example.core.filament.live

import android.content.Context
import android.util.Log
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.FilamentInstance
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Phase F Slice 2 — gltfio loader for the bundled CC0/CC-BY models.
 *
 * One cached [FilamentAsset] per model id (shared by every instance of
 * that model — the island and its stools all read from the same asset),
 * created with [AssetLoader] + [UbershaderProvider] (the stock glTF
 * PBR materials — no custom material needed) and fed with
 * [ResourceLoader] (the GLBs are self-contained: every texture is
 * embedded, so `loadResources` is synchronous and nothing is fetched).
 *
 * Failure is a value, never a crash: [loadAsset] returns null on ANY
 * failure (missing file, corrupt GLB, no renderables, out of memory)
 * and the renderer falls back to the model's box parts. The raw GLB
 * bytes stay cached so a destroyed asset reloads without re-reading
 * the APK.
 *
 * Lifecycle: created once in [FilamentKitchenRenderer.ensureEngine]
 * (after `Filament.init()`), destroyed in
 * [FilamentKitchenRenderer.destroy]. [Gltfio.init] loads the native
 * gltfio library; it is idempotent.
 */
class GltfModelLoader(
    private val appContext: Context,
    engine: Engine,
) {
    private val ubershaderProvider = UbershaderProvider(engine)
    private val resourceLoader = ResourceLoader(engine)
    private val assetLoader = AssetLoader(engine, ubershaderProvider, EntityManager.get())

    /** Live assets, one per model id. */
    private val assetCache = mutableMapOf<GltfModelId, FilamentAsset>()

    /** Raw GLB bytes, retained so a destroyed asset reloads without re-reading the APK. */
    private val bytesCache = mutableMapOf<GltfModelId, ByteBuffer>()

    init {
        try {
            Gltfio.init()
        } catch (e: Exception) {
            Log.w(TAG, "Gltfio.init failed", e)
        }
    }

    /**
     * Loads (or reuses) the cached asset for a model id. Returns null on
     * ANY failure — the caller renders the fallback box parts instead.
     */
    fun loadAsset(modelId: GltfModelId): FilamentAsset? {
        assetCache[modelId]?.let { return it }
        return try {
            val bytes = bytesCache.getOrPut(modelId) {
                val raw = appContext.assets.open(modelId.assetPath).use { it.readBytes() }
                ByteBuffer.allocateDirect(raw.size).order(ByteOrder.nativeOrder())
                    .apply { put(raw); flip() }
            }
            // A duplicate shares the content with an independent position:
            // createAsset must always see the buffer from the start.
            val asset = assetLoader.createAsset(bytes.duplicate()) ?: return null
            // GLBs are self-contained — loadResources pulls the embedded
            // buffers and textures in synchronously.
            resourceLoader.loadResources(asset)
            if (asset.renderableEntities.isEmpty()) {
                Log.w(TAG, "model ${modelId.assetPath} has no renderables, treating as failed")
                try {
                    assetLoader.destroyAsset(asset)
                } catch (_: Exception) {
                }
                return null
            }
            // The source blob is copied into Filament buffers by now;
            // release it so the GLB bytes are not held twice.
            try {
                asset.releaseSourceData()
            } catch (_: Exception) {
            }
            assetCache[modelId] = asset
            asset
        } catch (e: Exception) {
            Log.w(TAG, "model ${modelId.assetPath} failed to load", e)
            null
        }
    }

    /** One instance of a loaded asset (shares its geometry/materials). Null on failure. */
    fun createInstance(asset: FilamentAsset): FilamentInstance? = try {
        assetLoader.createInstance(asset)
    } catch (e: Exception) {
        Log.w(TAG, "createInstance failed", e)
        null
    }

    /** Destroys one cached asset (and all its instances) — safe to call for an unloaded id. */
    fun destroyAsset(modelId: GltfModelId) {
        assetCache.remove(modelId)?.let { asset ->
            try {
                assetLoader.destroyAsset(asset)
            } catch (_: Exception) {
            }
        }
    }

    fun destroy() {
        for (id in assetCache.keys.toList()) destroyAsset(id)
        try {
            assetLoader.destroy()
        } catch (_: Exception) {
        }
        try {
            resourceLoader.destroy()
        } catch (_: Exception) {
        }
        try {
            ubershaderProvider.destroyMaterials()
        } catch (_: Exception) {
        }
        try {
            ubershaderProvider.destroy()
        } catch (_: Exception) {
        }
        bytesCache.clear()
    }

    companion object {
        private const val TAG: String = "GltfModelLoader"
    }
}
