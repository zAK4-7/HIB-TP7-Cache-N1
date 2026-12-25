# TP7 — Cache de second niveau et suppression du N+1

Mesure réelle de trois optimisations Hibernate sur le même modèle `Auteur ← Livre` : cache L2, `JOIN FETCH` et Entity Graph.

## Résultats mesurés

```
=== Dataset: 20 authors x 5 books ===

=== 1. Naive read (N+1) ===
  statements=1, L2 hits=120, L2 misses=0, 35 ms

=== 2. JOIN FETCH ===
  statements=1, L2 hits=0, L2 misses=0, 71 ms

=== 3. Entity Graph ===
  statements=1, L2 hits=0, L2 misses=0, 26 ms

=== 4. Second level cache (same entity read twice) ===
  statements=0, L2 hits=2, L2 misses=0, 6 ms

=== 5. N+1 measured WITHOUT any cache ===
  naive read (no cache) : 21 SQL statements
  JOIN FETCH  (no cache) : 1 SQL statement(s)
  -> N+1 overhead: 20 extra round trips for 20 authors
```

### Le résultat clé

Le point 5 est la vraie démonstration du N+1 : **21 requêtes SQL** pour 20 auteurs au lieu de **1**.

`21 = 1 (les auteurs) + 20 (une requête par auteur pour ses livres)`. C'est exactement la signature `N+1`.

### Une observation importante

Aux points 1 à 3, `statements=1` **même en lecture naïve** : le cache L2 répond à la place de la base. Le N+1 est donc **masqué par le cache** — c'est pourquoi il faut une persistence unit sans cache (`noCachePU`) pour le mesurer honnêtement. Le point 1 montre `L2 hits=120` (20 auteurs + 100 livres), ce qui confirme que tout vient du cache.

## Configuration

**Cache L2** dans `persistence.xml` :

```xml
<property name="hibernate.cache.use_second_level_cache" value="true"/>
<property name="hibernate.cache.region.factory_class" value="jcache"/>
<property name="hibernate.jakarta.cache.provider" value="org.ehcache.jsr107.EhcacheCachingProvider"/>
<property name="hibernate.generate_statistics" value="true"/>
```

**Régions Ehcache** dans `ehcache.xml` — l'alias **doit** être le nom complet de la classe :

```xml
<cache alias="com.example.model.Auteur">
    <heap unit="entries">1000</heap>
    <expiry><ttl unit="minutes">60</ttl></expiry>
</cache>
```

**Entités** — `@Cache(READ_WRITE)` sur `Auteur`, sa collection `livres` et `Livre`.

## Les trois techniques

| Technique | Requêtes SQL | Déclaratif | Réutilisable |
|---|---|---|---|
| Lecture naïve | **21** | — | — |
| `JOIN FETCH` | **1** | non (dans la requête) | non |
| Entity Graph | **1** | oui (`@NamedEntityGraph`) | oui |
| Cache L2 | **0** (2e lecture) | oui (`@Cache`) | oui |

**JOIN FETCH** — une seule requête, mais la logique de chargement est enfouie dans le JPQL :

```java
"SELECT DISTINCT a FROM Auteur a LEFT JOIN FETCH a.livres ORDER BY a.nom"
```

Le `DISTINCT` est nécessaire : sans lui, un auteur avec 5 livres apparaît 5 fois.

**Entity Graph** — même résultat, mais le fetch plan est déclaré sur l'entité et réutilisable :

```java
@Entity
@NamedEntityGraph(name = "Auteur.livres", attributeNodes = @NamedAttributeNode("livres"))
```

**Cache L2** — deux lectures de la même entité dans deux `EntityManager` différents : la seconde ne touche pas la base (`statements=0`, `L2 hits=2`).

## Structure

```
src/main/java/com/example/
├── model/Auteur.java          @Cache + @NamedEntityGraph
├── model/Livre.java           @Cache
├── service/DataInitService.java   20 auteurs × 5 livres
├── service/PerformanceService.java 4 stratégies + comptage SQL
├── service/QueryStats.java    snapshot des statistiques Hibernate
└── App.java                   démonstration
src/main/resources/META-INF/persistence.xml   cachePU + noCachePU
src/main/resources/ehcache.xml
```

## Installation

```bash
mvn clean test
mvn exec:java
```

## Tests (5)

| Test | Ce qu'il prouve |
|---|---|
| `naiveReadIssuesOneQueryPerAuthorWithoutCache` | **exactement 21 requêtes** pour 20 auteurs |
| `joinFetchRemovesTheNPlusOne` | **1 seule requête** avec `JOIN FETCH`, 20 auteurs retournés |
| `entityGraphRemovesTheNPlusOne` | **1 seule requête** avec l'Entity Graph |
| `secondLevelCacheServesTheSecondRead` | `L2 hits >= 1` sur la 2ᵉ lecture |
| `cachedEntityIsTheSameForBothReads` | les deux lectures renvoient les mêmes données |

## Points durs rencontrés

- **Hibernate 6 a renommé la propriété JCache** : `hibernate.javax.cache.provider` (TP) devient `hibernate.jakarta.cache.provider`, et `region.factory_class=org.hibernate.cache.jcache.JCacheRegionFactory` devient `jcache`. Sans ça, `ClassNotFoundException`.
- **`ehcache` doit être pris avec le classifier `jakarta`** (`<classifier>jakarta</classifier>`), sinon l'implémentation JCache utilise `javax.cache` et le provider n'est pas trouvé.
- **`hibernate-jcache` doit être ajouté explicitement** : `hibernate-core` seul ne contient pas le `JCacheRegionFactory`.
- **`em.createEntityGraph(String)` retourne `EntityGraph<?>`**, non assignable à `EntityGraph<Auteur>`. Il faut la surcharge typée `createEntityGraph(Auteur.class)` puis `addAttributeNodes("livres")`.
- **Le cache L2 masque le N+1** : mesurer le N+1 avec le cache activé donne `statements=1`, ce qui laisse croire que la requête est bonne. Il faut une persistence unit `noCachePU` pour voir les 21 requêtes réelles.
- **Une base vide donne `statements=1`** : sans données seedées dans `noCachePU`, la boucle sur les auteurs ne s'exécute pas et le N+1 reste invisible.
- **`generate_statistics` est obligatoire** : sans lui, `getPrepareStatementCount()` renvoie 0 et la mesure est impossible.
