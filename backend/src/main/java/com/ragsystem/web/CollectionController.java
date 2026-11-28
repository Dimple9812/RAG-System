package com.ragsystem.web;

import com.ragsystem.collection.Collection;
import com.ragsystem.collection.CollectionRepository;
import com.ragsystem.collection.CollectionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Public: which collections exist and what's in them. */
@RestController
@RequestMapping("/api/v1/collections")
public class CollectionController {

    private final CollectionService collections;
    private final CollectionRepository repo;

    public CollectionController(CollectionService collections, CollectionRepository repo) {
        this.collections = collections;
        this.repo = repo;
    }

    @GetMapping
    public List<Collection> all() {
        return collections.all();
    }

    @GetMapping("/{id}")
    public Map<String, Object> one(@PathVariable String id) {
        Collection c = collections.require(id);
        return Map.of("collection", c, "documents", repo.documents(c.id()));
    }
}
