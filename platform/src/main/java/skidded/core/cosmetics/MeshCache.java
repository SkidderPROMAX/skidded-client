package skidded.core.cosmetics;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The cache of built meshes: the oldest unused one goes first as soon as the number of meshes or their size exceeds the
 * limit. A key describes everything that changes the mesh ("steve_grotesque_hd#lod0"). Render thread only: no synchronization.
 */
public final class MeshCache {
    /** Builds a mesh absent from the cache; called only once per key as long as the mesh stays cached. */
    public interface Builder {
        GeoMesh build();
    }

    private final LinkedHashMap<String, GeoMesh> map = new LinkedHashMap<String, GeoMesh>(16, 0.75f, true);
    private final int maxEntries;
    private final long maxBytes;
    private long bytes;
    private int hits;
    private int misses;
    private int evictions;

    public MeshCache(int maxEntries, long maxBytes) {
        if (maxEntries < 1 || maxBytes < 1) throw new IllegalArgumentException("cache limits: at least 1 mesh and 1 byte");
        this.maxEntries = maxEntries;
        this.maxBytes = maxBytes;
    }

    /** The mesh for this key: the cached one, otherwise the one the builder constructs (which enters the cache). */
    public GeoMesh get(String key, Builder builder) {
        GeoMesh mesh = map.get(key);
        if (mesh != null) {
            hits++;
            return mesh;
        }
        misses++;
        mesh = builder.build();
        map.put(key, mesh);
        bytes += mesh.bytes();
        trim(key);
        return mesh;
    }

    // The mesh just built is always kept, even if larger than the limit: rendering needs it right away.
    private void trim(String keep) {
        Iterator<Map.Entry<String, GeoMesh>> it = map.entrySet().iterator();
        while ((map.size() > maxEntries || bytes > maxBytes) && it.hasNext()) {
            Map.Entry<String, GeoMesh> eldest = it.next();
            if (eldest.getKey().equals(keep)) continue;
            bytes -= eldest.getValue().bytes();
            it.remove();
            evictions++;
        }
    }

    /** Empties the cache (model reload, variant change). */
    public void clear() {
        map.clear();
        bytes = 0;
    }

    public int size() {
        return map.size();
    }

    public long bytes() {
        return bytes;
    }

    public int hits() {
        return hits;
    }

    public int misses() {
        return misses;
    }

    public int evictions() {
        return evictions;
    }
}
