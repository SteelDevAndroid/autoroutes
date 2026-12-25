# Utiliser la supervision autoroutière

## Première ouverture

Démarrer la pile selon le [guide Docker](docker.md), puis ouvrir http://localhost:8080. Vérifier la provenance et l’état de connexion avant de lire les chiffres : la démonstration dans le navigateur et le simulateur Kafka produisent des données simulées. Une carte détaillée n’implique pas que le trafic soit issu de capteurs réels.

Avec le profil `auth`, se connecter avec `viewer` pour la consultation ou `admin` pour les opérations d’administration. Leurs mots de passe sont définis par `KEYCLOAK_VIEWER_PASSWORD` et `KEYCLOAK_ADMIN_USER_PASSWORD` dans `.env` ; les valeurs initiales de développement sont `changez-moi`. Sans ce profil, l’application locale ne présente pas d’écran de connexion. Le compte de la console Keycloak et celui de Grafana sont distincts des comptes applicatifs.

## Lire les compteurs et leurs courbes

| Indicateur | Mesure du compteur | Courbe |
|---|---|---|
| Entrées 1 h | Entrées observées sur l’heure glissante | Volume d’entrées par minute sur la dernière heure |
| Sorties 1 h | Sorties observées sur l’heure glissante | Volume de sorties par minute sur la dernière heure |
| Passages aujourd’hui | Cumul des passages de la journée | Volume de passages par minute sur la dernière heure |
| Anomalies | Anomalies en cours connues | Évolution du compteur depuis l’ouverture, limitée à une heure |
| Gares actives (15 min) | Gares avec activité récente / nombre de gares | Évolution de ce nombre depuis l’ouverture, limitée à une heure |

« Passages aujourd’hui » additionne les événements d’entrée et de sortie : il ne s’agit pas d’un nombre de véhicules uniques.

Dans le bandeau, « Entrées 1 h » et « Sorties 1 h » affichent uniquement une courbe, à la place du nombre. Le total reste accessible aux lecteurs d’écran ; le clic ouvre le classement associé. Les autres indicateurs conservent leur valeur numérique.

Le chiffre et la courbe des autres indicateurs peuvent donc avoir des unités différentes : `/min` désigne le débit de trafic de la courbe. Survoler celle-ci pour lire sa description et la période couverte, en heure de Paris. Un lecteur d’écran dispose de la même information.

Les deux courbes horaires portent les repères « −60 min », « −30 min » et « Maintenant » (repères allégés sur mobile). Les points restent à leur position temporelle réelle : une période partielle n’est pas étirée sur toute la largeur.

Survoler une minute affiche son heure de Paris, son volume par minute et le total disponible sur l’heure. Une minute absente reste signalée comme telle. Au clavier, placer le focus sur l’indicateur, puis utiliser les flèches gauche/droite pour parcourir les points et Échap pour fermer les détails. Le clic conserve l’accès au classement des gares.

La variation compare les totaux de deux heures consécutives de 60 minutes, sur la même référence temporelle. Elle apparaît uniquement si les 120 minutes sont connues et les données disponibles et à jour. Une référence nulle suivie de trafic affiche « Nouveau trafic » ; deux heures explicitement nulles donnent 0 %. Un manque de données ne produit aucun pourcentage.

Les états distinguent « Chargement… », « Historique partiel », « Aucune donnée », « Aucun trafic » (60 minutes explicitement nulles), « Historique indisponible » et « Données anciennes ». Le total d’une période partielle est nommé « Total disponible », avec sa couverture en minutes. Un échec de récupération ne transforme pas le dernier historique en données fraîches.

Les anomalies et les gares actives n’ont pas d’historique serveur de leur état : leur courbe reste un suivi local depuis l’ouverture. En démonstration, ou sans points de trafic enregistrés, la description précise aussi qu’il s’agit de l’évolution locale du compteur. Ce suivi ne sert jamais à calculer une variation du trafic entre deux heures. Les données absentes ne deviennent pas des zéros ; les anomalies partiellement connues peuvent afficher `≥`.

Une seule requête partagée couvre les deux heures nécessaires, chaque minute en direct. Elle est annulée lorsque l’onglet est masqué. En relecture, la période et ses deux heures de recul sont chargées une fois ; la comparaison suit l’horloge virtuelle. Le bouton « Plus d’indicateurs » déplie les passages du jour et les gares actives.

## Explorer une autoroute ou une concession

1. Ouvrir le panneau « Explorer le réseau » et rechercher une gare ou sélectionner un axe.
2. Dans « Concession autoroutière », sélectionner la société à mettre en évidence.
3. Zoomer pour lire les tronçons et ouvrir une fiche de gare pour consulter son activité.

Les commandes « 2D », « Perspective » et « Relief » changent l’angle de vue et conservent les sélections. « Relief » charge les altitudes [Mapterhorn](https://mapterhorn.com/attribution) lorsque le zoom atteint le niveau régional (7). Il nécessite un accès à `tiles.mapterhorn.com` depuis le navigateur. En cas d’échec, la carte reste inclinée et le relief peut être réessayé. Pour l’explorer en Maurienne, recherchez l’A43, puis utilisez « Parcourir les gares » et « Relief ».

« Voir sur la carte » cadre les gares de l’axe sélectionné. « Parcourir les gares » ouvre sa première fiche et donne accès aux gares précédente et suivante, dans un ordre géographique approximatif. « Cadrer la concession » utilise l’emprise des tronçons attribués dans les tuiles autoroutières.

Dans les trois modes, la vue nationale met en avant les grands axes et privilégie en direct la charge estimée des tronçons quand une couche de trafic est active. En région, les numéros d’axes et les noms des barrières apparaissent progressivement. En vue rapprochée, le nom et le double anneau de la gare sélectionnée ressortent du fond. Ses principaux flux affichent une flèche orientée et un volume libellé, par exemple « 240 véh. · 1 h ». Les tirets identifient la charge estimée des tronçons.

Les noms restent horizontaux. Pendant un déplacement, les repères suivent la carte et se réorganisent lorsque la caméra s’arrête. La perspective et le relief limitent les libellés d’axes vers l’horizon. L’ombrage du terrain reste discret pour préserver le contraste des routes.

Le cadrage tient compte de la fiche et de la légende. Sur téléphone, la gare reste visible dans la partie de la carte dégagée au-dessus de la fiche.

Une concession colore les sections dont le gestionnaire est identifié ; les sections sans attribution restent neutres. Ce choix aide à explorer le réseau et ne transforme pas les compteurs nationaux en compteurs de concession. Les sources et la couverture sont détaillées dans [Concessions](concessions.md).

## Comprendre les mouvements sur la carte

Les entrées et sorties sont des observations d’événements. Le chemin emprunté entre deux gares est une **estimation** à partir du graphe routier ; en l’absence de géométrie, la liaison reste schématique. La densité des points animés traduit le volume. Leur vitesse est illustrative. Le détail augmente avec le zoom.

L’état de connexion et l’heure de dernière donnée expliquent la fraîcheur de l’affichage. Quand les données deviennent anciennes, les animations se figent et les dernières valeurs restent consultables. Voir [Animation et fraîcheur](animation-trafic.md).

## Trafic routier mesuré et événements (DIR)

1. Dans « Couches et gares », cocher **Trafic mesuré (DIR)** pour afficher les vitesses et débits mesurés sur le réseau non concédé, et **Événements routiers (DIR)** pour afficher les accidents, bouchons, chantiers et fermetures.
2. Cliquer sur un point de mesure, un événement ou un tronçon pour ouvrir sa fiche :
   - un événement prévu apparaît en transparence avec la mention **Prévu** ; un événement dont la fin annoncée est passée n’est plus affiché, même si Bison Futé le publie encore ;
   - la fiche de tronçon affiche la vitesse (`km/h`), le débit (`véh./h`), l’état du trafic (`Fluide`, `Dense`, `Bouchonné`, `Bloqué` lorsque `dir-traficolor` est actif), la fraîcheur (`Temps réel`, `Récent`, `Dégradé`, `Périmé`), la méthode et la confiance de rattachement ainsi que l’historique (`6 min` ou `1 h`). Une mesure absente reste « – » et n’est jamais remplacée par zéro ;
   - les tronçons sans capteur ouvert (en particulier le réseau concédé) restent neutres et affichent **Non couvert**.
3. Le bouton **Sources** ouvre l’état des sources configurées (statut, dernière et prochaine collecte, Licence Ouverte 2.0 ; une source passe « Périmée » quand le collecteur ne donne plus de nouvelles) et compare séparément la couverture du **réseau non concédé (DIR)** et du **réseau concédé (SCA)**. En mode démonstration, ces jeux sont explicitement étiquetés « simulé ».

## Relire une période

Utiliser le mode relecture et choisir la période disponible dans l’historique. Les courbes de trafic suivent l’horloge de relecture, avec une fenêtre glissante d’une heure. L’état historique des anomalies n’est pas reconstitué. Revenir au direct pour retrouver les événements courants ; le suivi local du direct est séparé de celui de la relecture.

L’absence d’historique au démarrage d’une nouvelle base est normale : il se constitue à mesure que les événements sont enregistrés. Une interruption d’acquisition ne permet pas de déduire le trafic manquant.

## Résoudre les problèmes courants

| Symptôme | Vérification utile |
|---|---|
| Carte sans fond | Vérifier le tag frontend, `/cartography-manifest.json` et le retour HTTP 206 de `/tiles/france.pmtiles` ; suivre le [diagnostic Docker](dockerhub.md#fond-absent-ou-génération-arrêtée) |
| Compteurs immobiles | Lire la connexion et l’heure des données ; contrôler le simulateur, Kafka et le backend |
| Courbe courte ou absente | Vérifier `Suivi`, la présence d’événements enregistrés et la disponibilité de l’historique |
| Concession peu visible | Zoomer, vérifier le jeu cartographique et sa couverture d’attribution |
| Connexion refusée après modification de `.env` | Un mot de passe déjà persisté n’est pas remplacé par une simple modification du fichier ; voir [secrets persistés](docker.md#secrets-déjà-persistés) |

Pour le diagnostic, utiliser `docker compose -f compose.hub.yaml --profile full ps -a` et les journaux des services concernés. Ajouter les profils employés lors du lancement. Les volumes contiennent l’historique : `down -v` les supprime.
