# Extraits DATEX II enregistrés

Extraits réels des flux ouverts Bison Futé, téléchargés le 4 décembre 2026 entre 12 h 09 et 12 h 13 UTC depuis
`https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/`. Ils servent aux tests du futur service `collector` :
la CI n'appelle jamais un flux externe.

**Source et licence.** Données des directions interdépartementales des routes (DIR), publiées par Bison Futé
(ministère chargé des transports) et référencées sur transport.data.gouv.fr sous Licence Ouverte 2.0 (Etalab).
Attribution : « Bison Futé – DIR, Licence Ouverte 2.0 ».

**Méthode d'extraction.** Les éléments retenus (`siteMeasurements`, `situation`) sont recopiés octet pour octet depuis le
document téléchargé ; seuls les autres éléments de même niveau sont retirés. Aucune valeur n'est modifiée ni inventée.
Le script de sélection est décrit dans [`docs/sources-trafic.md`](../../../../../docs/sources-trafic.md#fixtures).

| Fichier | Origine | Contenu retenu |
|---|---|---|
| `qtv-dir/qtvDir-extrait.xml` | `QTV-DIR/qtvDir.xml`, publié à 13:11:46 (heure de Paris) | Deux stations par combinaison observée de `numberOfInputValuesUsed` nul ou non et de valeur nulle ou non, pour le débit et la vitesse |
| `qtv-dir/refDir-extrait.csv` | `QTV-DIR/refDir.csv` | Les lignes des stations de l'extrait précédent, en-tête compris (20 noms de colonnes pour 19 champs par ligne, tel que publié) |
| `evenementiel-dir/situation-3714680.xml` | `Evenementiel-DIR/grt/RRN/3714680.xml` | Fichier incrémental entier (une situation, mise à jour `allElementUpdate`) |
| `evenementiel-dir/content-extrait.xml` | `Evenementiel-DIR/grt/RRN/content.xml`, agrégat publié à 12:24:33 | La plus petite situation pour chaque type d'enregistrement rencontré (17 situations) |
| `traficolor-dir/TraficLyon-extrait.xml` | `TRAFICOLOR-DIR/TraficLyon/TraficLyon_DataTRT_20261204_130937.xml` | Deux sites par statut rencontré, dont les sites horodatés `1970-01-01` |
