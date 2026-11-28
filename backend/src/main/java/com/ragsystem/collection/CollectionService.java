package com.ragsystem.collection;

import com.ragsystem.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

@Service
public class CollectionService {

    public static final String KUBERNETES = "kubernetes";
    static final int MAX_COLLECTIONS = 25;

    private final CollectionRepository repo;

    public CollectionService(CollectionRepository repo) {
        this.repo = repo;
    }

    public List<Collection> all() {
        return repo.all();
    }

    public Collection require(String id) {
        return repo.find(id == null || id.isBlank() ? KUBERNETES : id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COLLECTION_NOT_FOUND", "No collection '" + id + "'"));
    }

    public Collection create(String name, String description) {
        String n = name == null ? "" : name.strip();
        if (n.isEmpty() || n.length() > 80) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_NAME", "A collection name needs 1 to 80 characters");
        }
        if (repo.all().size() >= MAX_COLLECTIONS) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_COLLECTIONS", "At most " + MAX_COLLECTIONS + " collections");
        }
        String id = slug(n);
        if (repo.find(id).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "COLLECTION_EXISTS", "A collection with this name already exists");
        }
        String d = description == null || description.isBlank() ? null : description.strip();
        if (d != null && d.length() > 300) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DESCRIPTION", "Descriptions are limited to 300 characters");
        }
        repo.insert(id, n, d);
        return require(id);
    }

    public void delete(String id) {
        Collection c = require(id);
        if (c.builtin()) {
            throw new ApiException(HttpStatus.CONFLICT, "BUILTIN_COLLECTION", "The built-in collection can't be deleted");
        }
        repo.delete(id);
    }

    static String slug(String name) {
        String s = Normalizer.normalize(name, Normalizer.Form.NFKD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (s.length() > 40) {
            s = s.substring(0, 40).replaceAll("-$", "");
        }
        return s.isEmpty() ? "collection-" + Long.toString(System.currentTimeMillis(), 36) : s;
    }
}
