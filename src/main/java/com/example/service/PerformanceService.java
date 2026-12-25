package com.example.service;

import java.util.List;

import com.example.model.Auteur;
import com.example.util.JpaUtil;

import jakarta.persistence.EntityGraph;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import jakarta.persistence.TypedQuery;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/**
 * Runs the same logical read with four strategies and returns the number of
 * SQL statements each one needed. This is the measurement core of the TP.
 */
public class PerformanceService {

    /** Naive read: authors first, then one select per author for the books. */
    public QueryStats withoutOptimisation() {
        Statistics stats = QueryStats.statistics();
        stats.clear();
        long start = System.nanoTime();

        EntityManager em = JpaUtil.getFactory().createEntityManager();
        int total = 0;
        try {
            List<Auteur> auteurs = em.createQuery("SELECT a FROM Auteur a ORDER BY a.nom", Auteur.class)
                    .getResultList();
            for (Auteur auteur : auteurs) {
                total += auteur.getLivres().size();
            }
        } finally {
            em.close();
        }
        long nanos = System.nanoTime() - start;
        return new QueryStats(stats.getPrepareStatementCount(), stats.getEntityLoadCount(), 0,
                stats.getSecondLevelCacheHitCount(), stats.getSecondLevelCacheMissCount(), nanos);
    }

    /** JOIN FETCH: one single select for authors and books. */
    public QueryStats withJoinFetch() {
        Statistics stats = QueryStats.statistics();
        stats.clear();
        long start = System.nanoTime();

        EntityManager em = JpaUtil.getFactory().createEntityManager();
        try {
            List<Auteur> auteurs = em.createQuery(
                    "SELECT DISTINCT a FROM Auteur a LEFT JOIN FETCH a.livres ORDER BY a.nom",
                    Auteur.class).getResultList();
            for (Auteur auteur : auteurs) {
                auteur.getLivres().size();
            }
        } finally {
            em.close();
        }
        long nanos = System.nanoTime() - start;
        return new QueryStats(stats.getPrepareStatementCount(), stats.getEntityLoadCount(), 0,
                stats.getSecondLevelCacheHitCount(), stats.getSecondLevelCacheMissCount(), nanos);
    }

    /** Entity Graph: the fetch plan is declared on the entity, JPQL stays plain. */
    public QueryStats withEntityGraph() {
        Statistics stats = QueryStats.statistics();
        stats.clear();
        long start = System.nanoTime();

        EntityManager em = JpaUtil.getFactory().createEntityManager();
        try {
            EntityGraph<Auteur> graph = em.createEntityGraph(Auteur.class);
            graph.addAttributeNodes("livres");
            TypedQuery<Auteur> query = em.createQuery("SELECT a FROM Auteur a ORDER BY a.nom", Auteur.class);
            query.setHint("jakarta.persistence.fetchgraph", graph);
            List<Auteur> auteurs = query.getResultList();
            for (Auteur auteur : auteurs) {
                auteur.getLivres().size();
            }
        } finally {
            em.close();
        }
        long nanos = System.nanoTime() - start;
        return new QueryStats(stats.getPrepareStatementCount(), stats.getEntityLoadCount(), 0,
                stats.getSecondLevelCacheHitCount(), stats.getSecondLevelCacheMissCount(), nanos);
    }

    /**
     * Second level cache read: the entity is fetched by id twice in two separate
     * EntityManagers. The second read must not hit the database.
     */
    public QueryStats readByIdWithCache(Long id) {
        Statistics stats = QueryStats.statistics();
        stats.clear();
        long start = System.nanoTime();

        for (int i = 0; i < 2; i++) {
            EntityManager em = JpaUtil.getFactory().createEntityManager();
            try {
                Auteur auteur = em.find(Auteur.class, id);
                if (auteur != null) {
                    auteur.getNom();
                }
            } finally {
                em.close();
            }
        }
        long nanos = System.nanoTime() - start;
        return new QueryStats(stats.getPrepareStatementCount(), stats.getEntityLoadCount(), 0,
                stats.getSecondLevelCacheHitCount(), stats.getSecondLevelCacheMissCount(), nanos);
    }
    /**
     * Runs the naive read on the no-cache persistence unit, which is the only
     * way to observe the real N+1 cost: with the second level cache enabled the
     * books are served from the cache and no extra select is issued.
     */
    public long naiveStatementCountWithoutCache() {
        EntityManagerFactory emf = Persistence.createEntityManagerFactory("noCachePU");
        seedNoCache(emf);
        EntityManager em = null;
        try {
            Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
            stats.clear();
            em = emf.createEntityManager();
            List<Auteur> auteurs = em.createQuery("SELECT a FROM Auteur a ORDER BY a.nom", Auteur.class)
                    .getResultList();
            for (Auteur auteur : auteurs) {
                auteur.getLivres().size();
            }
            return stats.getPrepareStatementCount();
        } finally {
            if (em != null) {
                em.close();
            }
            emf.close();
        }
    }

    /** Same read, JOIN FETCH, no cache: one select whatever the row count. */
    public long joinFetchStatementCountWithoutCache() {
        EntityManagerFactory emf = Persistence.createEntityManagerFactory("noCachePU");
        seedNoCache(emf);
        EntityManager em = null;
        try {
            Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
            stats.clear();
            em = emf.createEntityManager();
            List<Auteur> auteurs = em.createQuery(
                    "SELECT DISTINCT a FROM Auteur a LEFT JOIN FETCH a.livres ORDER BY a.nom",
                    Auteur.class).getResultList();
            for (Auteur auteur : auteurs) {
                auteur.getLivres().size();
            }
            return stats.getPrepareStatementCount();
        } finally {
            if (em != null) {
                em.close();
            }
            emf.close();
        }
    }

    /** Inserts the same 20x5 data set into the no-cache database. */
    private void seedNoCache(EntityManagerFactory emf) {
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
        } catch (RuntimeException ex) {
            if (em.getTransaction().isActive()) {
                em.getTransaction().rollback();
            }
            throw ex;
        } finally {
            em.close();
        }
    }
}
