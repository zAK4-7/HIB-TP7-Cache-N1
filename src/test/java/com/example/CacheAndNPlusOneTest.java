package com.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.model.Auteur;
import com.example.service.DataInitService;
import com.example.service.QueryStats;
import com.example.util.JpaUtil;

import jakarta.persistence.EntityGraph;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import jakarta.persistence.TypedQuery;

class CacheAndNPlusOneTest {

    @AfterAll
    static void shutdown() {
        JpaUtil.shutdown();
    }

    @BeforeEach
    void seed() {
        new DataInitService().init();
    }

    // --------------------------------------------------------------- N+1

    @Test
    void naiveReadIssuesOneQueryPerAuthorWithoutCache() {
        EntityManagerFactory emf = Persistence.createEntityManagerFactory("noCachePU");
        try {
            seedInto(emf);
            Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
            stats.clear();

            EntityManager em = emf.createEntityManager();
            try {
                List<Auteur> auteurs = em.createQuery("SELECT a FROM Auteur a", Auteur.class).getResultList();
                for (Auteur a : auteurs) {
                    a.getLivres().size();
                }
            } finally {
                em.close();
            }

            long statements = stats.getPrepareStatementCount();
            assertEquals(DataInitService.AUTEUR_COUNT + 1, statements,
                    "1 select for the authors + 1 per author: the N+1 signature");
        } finally {
            emf.close();
        }
    }

    @Test
    void joinFetchRemovesTheNPlusOne() {
        EntityManagerFactory emf = Persistence.createEntityManagerFactory("noCachePU");
        try {
            seedInto(emf);
            Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
            stats.clear();

            EntityManager em = emf.createEntityManager();
            try {
                List<Auteur> auteurs = em.createQuery(
                        "SELECT DISTINCT a FROM Auteur a LEFT JOIN FETCH a.livres", Auteur.class)
                        .getResultList();
                for (Auteur a : auteurs) {
                    a.getLivres().size();
                }
                assertEquals(DataInitService.AUTEUR_COUNT, auteurs.size());
            } finally {
                em.close();
            }

            assertEquals(1, stats.getPrepareStatementCount(),
                    "JOIN FETCH loads everything in a single select");
        } finally {
            emf.close();
        }
    }

    @Test
    void entityGraphRemovesTheNPlusOne() {
        EntityManagerFactory emf = Persistence.createEntityManagerFactory("noCachePU");
        try {
            seedInto(emf);
            Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
            stats.clear();

            EntityManager em = emf.createEntityManager();
            try {
                EntityGraph<Auteur> graph = em.createEntityGraph(Auteur.class);
                graph.addAttributeNodes("livres");
                TypedQuery<Auteur> query = em.createQuery("SELECT a FROM Auteur a", Auteur.class);
                query.setHint("jakarta.persistence.fetchgraph", graph);
                for (Auteur a : query.getResultList()) {
                    a.getLivres().size();
                }
            } finally {
                em.close();
            }

            assertEquals(1, stats.getPrepareStatementCount(),
                    "the entity graph loads the collection in the same select");
        } finally {
            emf.close();
        }
    }

    // --------------------------------------------------------------- cache

    @Test
    void secondLevelCacheServesTheSecondRead() {
        Long id;
        EntityManager em = JpaUtil.getFactory().createEntityManager();
        try {
            id = em.createQuery("SELECT a.id FROM Auteur a ORDER BY a.id", Long.class)
                    .setMaxResults(1).getSingleResult();
        } finally {
            em.close();
        }

        Statistics stats = QueryStats.statistics();
        stats.clear();

        // two reads in two different persistence contexts
        for (int i = 0; i < 2; i++) {
            EntityManager reader = JpaUtil.getFactory().createEntityManager();
            try {
                assertNotNull(reader.find(Auteur.class, id));
            } finally {
                reader.close();
            }
        }

        assertTrue(stats.getSecondLevelCacheHitCount() >= 1,
                "the second read must be served by the L2 cache");
    }

    @Test
    void cachedEntityIsTheSameForBothReads() {
        Long id;
        EntityManager em = JpaUtil.getFactory().createEntityManager();
        try {
            id = em.createQuery("SELECT a.id FROM Auteur a ORDER BY a.id", Long.class)
                    .setMaxResults(1).getSingleResult();
        } finally {
            em.close();
        }

        String firstNom;
        EntityManager em1 = JpaUtil.getFactory().createEntityManager();
        try {
            firstNom = em1.find(Auteur.class, id).getNom();
        } finally {
            em1.close();
        }

        EntityManager em2 = JpaUtil.getFactory().createEntityManager();
        try {
            assertEquals(firstNom, em2.find(Auteur.class, id).getNom());
        } finally {
            em2.close();
        }
    }

    // -------------------------------------------------------------- helpers

    private void seedInto(EntityManagerFactory emf) {
        EntityManager em = emf.createEntityManager();
        try {
            Long count = em.createQuery("select count(a) from Auteur a", Long.class).getSingleResult();
            if (count != null && count > 0) {
                return;
            }
            em.getTransaction().begin();
            for (int i = 1; i <= DataInitService.AUTEUR_COUNT; i++) {
                Auteur auteur = new Auteur("Auteur " + i);
                for (int j = 1; j <= DataInitService.LIVRES_PAR_AUTEUR; j++) {
                    auteur.ajouterLivre(new com.example.model.Livre("Livre " + i + "-" + j));
                }
                em.persist(auteur);
            }
            em.getTransaction().commit();
        } finally {
            em.close();
        }
    }
}
