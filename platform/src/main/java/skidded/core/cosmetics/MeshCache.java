package skidded.core.cosmetics;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Le cache des maillages construits : le plus ancien inutilisé part le premier dès que le nombre de maillages ou leur taille dépasse la
 * limite. Une clé décrit tout ce qui change le maillage (« steve_grotesque_hd#lod0 »). Réservé au fil de rendu : aucune synchronisation.
 */
public final class MeshCache {
    /** Fabrique un maillage absent du cache ; appelée une seule fois par clé tant que le maillage reste en cache. */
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
        if (maxEntries < 1 || maxBytes < 1) throw new IllegalArgumentException("limites du cache : au moins 1 maillage et 1 octet");
        this.maxEntries = maxEntries;
        this.maxBytes = maxBytes;
    }

    /** Le maillage de cette clé : celui du cache, sinon celui que la fabrique construit (et qui entre au cache). */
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

    // Le maillage qu'on vient de construire reste toujours, même plus gros que la limite : le rendu en a besoin tout de suite.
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

    /** Vide le cache (rechargement du modèle, changement de variante). */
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
