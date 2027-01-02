# Guide de HikeWithVertigo pour Android

L'application lit la trace GPX d'une randonnée, mesure le relief autour du sentier et signale les
passages qui peuvent être difficiles quand on a le vertige.

> **Elle aide à préparer une sortie, elle ne garantit pas votre sécurité.** Elle ne voit ni la largeur du
> sentier, ni la végétation, ni la neige, ni les petites vires. Ne rien détecter ne veut pas dire
> qu'il n'y a pas de danger.

## Ouvrir une randonnée

- Touchez **Choisir un fichier GPX**, ou **Essayer l'exemple** pour découvrir l'application.
- Depuis une autre application (navigateur, messagerie, fichiers), ouvrez ou partagez le GPX, puis
  choisissez HikeWithVertigo.

<p class="screens">
<img src="images/fr/home.webp" width="240" alt="Écran d'accueil : choisir un fichier GPX ou essayer l'exemple">
<img src="images/fr/map.webp" width="240" alt="Le parcours ouvert : carte 3D, profil et résumé">
</p>

Si le relief n'arrive pas en entier, l'application affiche une erreur plutôt qu'un résultat trop
optimiste. Touchez **Réessayer** quand le réseau est meilleur.

## Lire le résultat

- **Carte 3D** : un doigt la déplace, deux doigts zooment et tournent. Touchez un passage pour vous en approcher.
  Pour le désélectionner, touchez la croix de son étiquette ou la carte à côté du sentier : la vue ne bouge pas.
- **Boutons à gauche de la carte** : la boussole remet le nord en haut, **2D** montre le parcours de dessus et **3D** le relief,
  **+** et **−** zooment.
- **Équipements** : ponts, échelles, câbles, mains courantes et via ferrata connus d'OpenStreetMap sont dessinés en 3D sur le
  sentier. Ce sont des symboles, agrandis de loin pour rester visibles : l'équipement réel peut être différent.
- **Calques** : choisissez le fond de carte (Plan IGN, Photo, OpenStreetMap) et affichez les courbes de niveau.
- **Arbres et rochers** : de près, la carte montre les conifères, les feuillus, les buissons et les rochers, d'après les
  données de l'IGN. C'est un décor approximatif, qui peut cacher le vide ou ignorer une coupe récente : il ne change rien
  aux notes. Pour l'enlever, touchez **Calques**, puis **Arbres et rochers**.
- **Profil** : glissez le doigt dessus pour situer un point sur la carte.
- **Détails** : en portrait, balayez le bloc du bas vers le haut. En paysage, ils sont à gauche de la
  carte ; la flèche en haut du panneau les cache ou les ramène.
- L'icône d'information d'un passage explique sa note, critère par critère.

<p class="screens">
<img src="images/fr/section.webp" width="240" alt="Un passage choisi sur la carte, avec son étiquette">
<img src="images/fr/layers.webp" width="240" alt="Le menu Calques">
<img src="images/fr/calc.webp" width="240" alt="Le calcul de la note d'un passage">
</p>

Les quatre niveaux vont de **Sensible** à **Extrême**. « Quatre niveaux de difficulté », dans le menu, les décrit.

## Régler votre sensibilité

Dans les détails, choisissez **Gêne légère**, **Vertige marqué** ou **Vertige fort**. Vous pouvez aussi
régler chaque critère, par exemple si seule la hauteur du vide vous gêne. Les passages sont
recalculés aussitôt. Tant que des critères sont modifiés, la carte affiche « critères modifiés » sous le
nombre de passages ; **Rétablir les réglages** revient à ceux de départ.

<p class="screens">
<img src="images/fr/details.webp" width="240" alt="Le choix de la sensibilité, au-dessus de la liste des passages">
</p>

## Voir un passage à pied

Choisissez un passage sur la carte, puis touchez le bouton vert de son étiquette. Les flèches font avancer et
reculer, et un doigt fait tourner le regard. Cette vue peut mettre mal à l'aise : quittez-la à tout
moment avec **Revenir à la carte**.

Le bouton en haut à droite enlève les arbres et les rochers, qui peuvent cacher le vide.

Sur le fond Photo, un grain est ajouté au sol tout près de vous, car la photo aérienne n'y a plus de détail. Il est
inventé : ne vous y fiez pas pour juger le terrain. Sans réseau, les arbres lointains ne sont pas affichés.

<p class="screens">
<img src="images/fr/walk.webp" width="240" alt="Un passage vu à hauteur des yeux">
</p>

## Partir sans réseau

1. Ouvrez la randonnée chez vous, puis touchez **Hors ligne** dans les détails.
2. Touchez **Enregistrer cette randonnée**.
3. Attendez la mention **Complète : s'ouvre sans réseau**.

Vous pouvez en garder plusieurs. Le fond OpenStreetMap n'est pas disponible hors ligne.

<p class="screens">
<img src="images/fr/offline.webp" width="240" alt="Enregistrer une randonnée pour l'ouvrir sans réseau">
</p>

## Être prévenu en marchant

1. Ouvrez la randonnée, puis touchez **Démarrer la rando** dans les détails.
2. Autorisez la position **exacte** et les notifications.
3. Choisissez à quelle distance être prévenu, puis démarrez.

**Trois vibrations longues** annoncent un passage. **Deux courtes** signalent un GPS perdu ou une
sortie du parcours. Les alertes durent, écran éteint aussi, tant que la notification de la rando est
affichée.

<p class="screens">
<img src="images/fr/hike.webp" width="240" alt="Réglage de l'alerte avant de démarrer la rando">
</p>

- Désactivez l'économiseur de batterie : il peut couper le GPS.
- Arrêtez les alertes à la fin, elles consomment de la batterie.
- Le GPS peut se tromper, surtout près des falaises et en forêt. Fiez-vous d'abord à ce que vous voyez.

## Exporter

En bas des détails : trace GPX annotée, image de la carte ou rapport PDF à imprimer. Ces fichiers contiennent
tout le parcours ; pensez-y avant de les partager. Votre position n'y figure jamais.

<p class="screens">
<img src="images/fr/exports.webp" width="240" alt="Les trois exports, en bas des détails">
</p>

## Mettre à jour

L'application cherche une nouvelle version une fois par jour au plus, quand vous l'ouvrez, et vous la propose. Touchez
**Mettre à jour**, puis confirmez. La première fois, Android demande aussi d'autoriser l'application à en installer d'autres.
Vos randonnées enregistrées sont conservées.

Dans le menu, **Rechercher une mise à jour** le fait tout de suite, et **Vérifier chaque jour** se désactive.

## Vie privée

Votre fichier et votre position restent sur le téléphone. Les services de carte ne reçoivent que
le secteur approximatif de la randonnée et les zones de carte que vous affichez. GitHub, interrogé pour les
mises à jour, n'apprend rien de vos randonnées. L'application n'a ni compte, ni publicité, ni mesure d'audience.
