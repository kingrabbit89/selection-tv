# Import facultatif d'un magazine Télérama

Le magazine fourni complète la découverte et, à partir de S43, constitue le
point de départ des premières suggestions de la présélection. Sur décision de
l’utilisateur, sa grille est la référence des titres imprimés, chaînes, jours
et heures pour la cible après revue de transcription. Le parcours courant
continue sans PDF. L’import seul ne sélectionne aucune œuvre, ne coche aucun
flag et ne certifie ni une transcription ni la couverture.

## Portée de l’autorité

Appliquer `schedule_authority` dans `data/editorial-config.json` et la règle de
`AUTOMATION.md`. Le lot expose une référence de grille avec les pointeurs PDF ;
les anciennes valeurs Web restent disponibles. Une extraction incertaine demande
une lecture de page, pas une nouvelle grille indépendante pour confirmer la
ligne lisible. Les flags techniques anciens `requires_title_review` et
`requires_broadcast_confirmation` ne demandent plus, dans ce périmètre, une
seconde preuve de diffusion : la revue de la ligne imprimée fournit la référence.

L’inventaire Web garde ses lignes, URLs et comptes réellement relevés. Une
référence PDF est un pointeur de papier ; ne pas fabriquer une URL Web pour la
faire entrer dans un champ de source. Appliquer ses valeurs de grille dans les
propositions revues en conservant séparément la provenance de l’arbitrage.

Le rappel des omissions reste une vraie comparaison. Consigner dans
`coverage.grid_authority_reviews` les empreintes/pages, dates/chaînes, lignes
acceptées, date de revue, omissions résolues et limites. Ne pas cocher une
indépendance EPG inconnue. Après achèvement réel de cette revue et des contrôles
hors PDF, l’arbitrage Télérama peut soutenir l’attestation globale de couverture.
Une absence dans l’extraction films/documentaires ne prouve pas une absence
dans le magazine : lire les pages utiles ou utiliser les sources ordinaires.

Les offres, expirations, versions, critique indépendante, notes, visuels et liens
restent à vérifier. Une correction officielle ultérieure sur le même événement
est enregistrée et peut remplacer l’horaire imprimé ; un simple écart d’agrégateur
reste documenté et ne déclenche pas une enquête sans fin. Sans magazine valide
pour la cible, le fonctionnement Web existant reste disponible.

## Un PDF fourni

L'extraction locale utilise Python3 et `pdfplumber` (version testée : 0.11.9).
Cette dépendance est nécessaire uniquement pour lire un nouveau PDF ; les
rapports déjà extraits se reprennent avec les outils Node existants.
`pdftotext` (Poppler), s'il est disponible, accélère le repérage des pages ;
les faits et les positions restent extraits par `pdfplumber`.

```sh
python3 -m pip install pdfplumber==0.11.9
node scripts/editorial-production-flow.mjs YYYY-Sxx --ref SHA_CANDIDATE \
  --out-dir /tmp/lot-avec-magazine --telerama-pdf /chemin/magazine.pdf
```

Le PDF doit correspondre à la semaine samedi-vendredi de la cible. Un PDF texte
avec les bandeaux et polices du format vérifié est pris en charge. Le parseur
déduplique les glyphes, sépare les colonnes et les sections de chaînes, relève
les titres factuels en gras marqués film/documentaire et reporte les horaires
après minuit au jour civil suivant. Le PDF d'origine est conservé ; l'outil
ne le publie pas. Le rapport de grille ne recopie ni article ni critique ni
symbole de notation. Le complément éditorial ci-dessous conserve séparément
l'appréciation native et une courte paraphrase relue. Une ligne incertaine
reste rejetée et tracée, jamais reconstituée.

Un numéro double (« Du 26 / 12 / 2026 au 8 / 1 / 2027 ») couvre deux semaines
entières. `prepare-telerama-input.py` prépare la première, ou celle donnée par
`--week` ; chaque semaine a son propre import, où les pages de grille de l'autre
semaine sont tracées (`other_week_of_double_issue`) sans être lues.

Les scans sans texte, autres mises en page et pages non reconnues demandent une
revue manuelle ou une préparation OCR distincte ; ils ne deviennent pas une
grille complète validée. Un PDF dont le texte est converti en tracés suit la
section ci-dessous. La première nuit du samedi peut être dans le numéro
précédent ; cette limite reste visible. Les lignes retenues doivent être relues ; leur titre imprimé, chaîne, jour et
heure font alors autorité sans enquête sur le fournisseur EPG. Les corrections
officielles ultérieures datées restent consignées. Certaines ligatures du PDF peuvent
perdre une lettre : `requires_title_review` impose une revue du titre avant
son rapprochement définitif.

Le dossier contient `telerama-report.json`, le lot rapproché du catalogue et un
`telerama-handoff.json` s'il y a un supplément nouveau. Le rapport conserve
l'empreinte, la taille et le nombre de pages du PDF, les pages/rectangles des
observations, la date de grille et les dates civiles. La publication du magazine,
l'extraction et l'import sont distincts d'une consultation du diffuseur : aucune
date `checked_at` ni URL Web n'est inventée.

## PDF dont le texte est converti en tracés

Un numéro peut arriver sans aucune couche de texte, chaque glyphe étant un tracé
vectoriel (n° 4008, S46). Le rendu reste net et `pdfplumber` n'y lit aucun
caractère. `scripts/telerama-outline-text.py` reconstruit alors les caractères en
identifiant chaque tracé parmi les polices embarquées de numéros précédents qui
ont du texte, puis les parseurs habituels s'exécutent sur ce résultat avec leurs
contrôles. La bascule n'a lieu que si aucune page du PDF n'a de caractère ; une
couverture seule sans texte ne la déclenche pas.

```sh
python3 -m pip install pdfplumber==0.11.9 fonttools==4.68.0
python3 scripts/telerama-outline-text.py /chemin/magazine.pdf \
  --reference-pdf /chemin/numero-precedent-1.pdf \
  --reference-pdf /chemin/numero-precedent-2.pdf \
  --reference-pdf /chemin/numero-precedent-3.pdf
```

Cette commande est facultative : elle prépare à l'avance la reconstruction (environ
6 minutes pour 148 pages et trois références) dans un cache temporaire, réutilisée ensuite
tant que le PDF, les références et l'outil n'ont pas changé. `--out-dir` l'écrit dans
un dossier nouveau pour l'inspecter ; le dépôt est refusé comme destination, car ni
PDF, ni texte reconstruit, ni contour de police n'y sont conservés.
`SELECTION_TV_TELERAMA_OUTLINE_CACHE` déplace le cache.

`prepare-telerama-input.py`, `editorial-telerama-pdf.py`,
`editorial-telerama-editorial.py` et les commandes `grid-ratings` et `printed` de
`editorial-telerama-kit.py` acceptent les mêmes `--reference-pdf`. Sans cette option
ils lisent `SELECTION_TV_TELERAMA_REFERENCE_PDFS` (chemins séparés par `;` sous
Windows, `:` ailleurs), seule voie pour `editorial-production-flow.mjs` et
`editorial-telerama-grid-inventory.mjs`. Sans référence, un PDF sans texte est refusé
avec ce message. `grid-samples` ne lit que des images et n'a besoin de rien.

Contrôles et limites :

- Un tracé qui ne correspond à aucune référence n'entre jamais dans le texte. Les
  tracés inconnus comprennent aussi les filets et logos, leur nombre (`unknown_paths`
  dans `parser`) n'est donc pas un taux d'erreur.
- `parser.text_layer` et `parser.text_layer_references` (empreintes des références)
  tracent l'origine du texte de `telerama.json`. Le schéma de
  `telerama-editorial.json` n'a pas ces champs : un avertissement le signale dans
  `warnings`, comme dans `telerama.json`.
- Une forme proche peut être mal identifiée. La revue d'import compare donc les
  lignes reconstruites à des images de page, distinctes du texte reconstruit, et les
  titres de critique lus sur l'image corrigent `reviewed_title`.
- Les références doivent venir de numéros récents : une police absente laisse ses
  glyphes hors du texte, donc des lignes rejetées et tracées, jamais inventées.
- Deux ajustements du parseur sont propres à ces positions reconstruites. La
  distance d'une heure à sa marge de colonne passe de 3 à 3,4 pt pour un texte
  reconstruit seulement (S46 : heures à un chiffre jusqu'à 3,3 pt, autres lignes à 5,1 pt
  ou plus). Une heure sans blanc avant un titre commençant par un nombre
  (« 11.10100% immo ») n'est coupée que si le chiffre suivant saute au-delà du pas
  régulier des minutes ; « 12.345 » reste rejeté. Les PDF avec texte gardent leur
  extraction inchangée.

## Réemploi d'une extraction

```sh
node scripts/editorial-production-flow.mjs YYYY-Sxx --ref SHA_CANDIDATE \
  --out-dir /tmp/lot-avec-extraction --telerama-report /chemin/telerama-report.json
```

Après revue de l'extraction, son handoff peut être importé sous bail sur sa base
exacte avec les mêmes contrôles et empreintes que les autres checkpoints :

```sh
node scripts/editorial-handoff.mjs check /tmp/lot-avec-extraction/telerama-handoff.json
node scripts/editorial-handoff.mjs apply /tmp/lot-avec-extraction/telerama-handoff.json
```

Il ajoute uniquement `research.supplementary_sources`, sans changer les autres
champs du checkpoint. Exigences restantes, métriques, preuves, inventaire,
couverture, cartes, catalogue et manifeste sont conservés. Une recherche déjà
scellée ou prête refuse un nouvel import. Le même PDF est idempotent ; une
extraction différente du même PDF exige de revoir le supplément existant.

Les passages suivants chargent les observations sauvegardées au SHA exact avec
leurs pointeurs de page, sans relire le PDF et sans accès réseau supplémentaire.
Un titre différent au même créneau devient une contradiction à examiner ; il
ne remplace pas silencieusement le relevé existant. Les correspondances au catalogue restent des identités/versions à vérifier ;
la préférence de grille ne crée ni alias canonique ni carte complète.

## Entrée préparée et parcours sans magazine

Une extraction relue peut aussi être sauvegardée comme entrée facultative
`data/editorial-inputs/YYYY-Sxx/telerama.json`. Le producteur la joint alors aux
lots en lecture seule depuis le Git exact, sans écrire sur une candidate occupée.
La présence de ce fichier matérialise le PDF fourni pour cette semaine ; aucune
tâche ne l'exige pour commencer ou continuer. Si le même PDF est déjà sauvegardé
dans la recherche, il n'est pas joint une seconde fois.

```sh
node scripts/editorial-production-flow.mjs YYYY-Sxx --ref SHA_CANDIDATE \
  --out-dir /tmp/lot-sans-magazine --without-telerama
```

Cette option ignore le supplément dans le lot et conserve tous les fichiers et
preuves sauvegardés. Sans PDF, entrée préparée ou supplément de recherche, le
plan de travail applique le parcours Web complet de `AUTOMATION.md`, sans
attendre de magazine ni de preuve d’amont EPG. La cadence, le budget,
les seuils et la publication protégée gardent leurs règles actuelles.

## Inventaire tiré de la grille complète (à partir de S44)

À partir de `quality_gates.telerama_grid_authority_from_week`, la grille
imprimée complète peut constituer l’inventaire brut de la semaine, sans relevé
Web des grilles (règle complète dans `AUTOMATION.md`). L’entrée
`data/editorial-inputs/YYYY-Sxx/telerama.json` du même PDF doit d’abord être
fusionnée sur `main` par le protocole d’import ci-dessous : c’est elle qui fixe
l’empreinte que chaque ligne cite. Ensuite :

```sh
node scripts/editorial-telerama-grid-inventory.mjs YYYY-Sxx --ref SHA_CANDIDATE \
  --out-dir /tmp/grille-nouvelle --telerama-pdf /chemin/magazine.pdf
```

`--report extraction.json` reprend une extraction `--scope all-programmes` déjà
faite (environ 80 s pour un numéro). Sous Windows, le flux désactive le tri
`pdftotext` (`SELECTION_TV_PDF_TRIAGE=off`) et appelle `python`. Le dossier
contient :

- `grid-inventory-handoff.json` : l’inventaire (mode `telerama-grid-authority`)
  et la couverture (`coverage.grid_inventory`), à importer sous bail avec
  `editorial-handoff.mjs check|apply` comme les autres checkpoints ;
- `grid-inventory-report.json` : lignes par jour, doublons exacts écartés,
  créneaux où deux titres coexistent (à relire), portée imprimée par chaîne,
  limites et `transcription_review_template`.

Le modèle de revue propose une page par jour et cinq lignes de cette page. Ce
n’est pas une revue : relire réellement chaque page entière contre l’extraction,
puis noter chaque ligne `matches`, `corrected` ou `added` (avec une note), la
date réelle, la méthode et les écarts. Corriger ou ajouter les lignes dans
l’inventaire ; une ligne ajoutée porte sa page et sa position. Les validateurs
refusent une revue de moins de 7 pages ou de 35 lignes, ou une ligne absente
de l’inventaire.

Un inventaire Web déjà enregistré n’est remplacé qu’avec
`--replace-web-inventory` ; il reste dans Git au SHA de base, et
`full_week_reaudit_completed` repasse à faux. Un inventaire de grille déjà
enregistré pour ce PDF n’est jamais reconstruit par-dessus ses corrections.
La portée imprimée est mesurée par chaîne : jours et nuits imprimés, première
ligne de journée habituelle et plus long écart habituel entre deux horaires.
Les heures que le magazine n’imprime pas (nuits et matinées des chaînes
cinéma, journée de la plupart des chaînes du câble) restent consignées comme
limites, jamais comme relevées. Aucune chaîne n’est déclarée complète.

## Méthode simple depuis un nouveau chat

Pour chaque prochain magazine, ouvrir un nouveau chat **Work** dans le projet
« Sélection TV / Jellyfin », joindre le PDF et demander :

> Importe ce Télérama pour la semaine qu'il couvre dans kingrabbit89/selection-tv.
> Lis docs/EDITORIAL-TELERAMA.md sur main et applique son protocole d'import.
> Sauvegarde la grille, les appréciations et de courts résumés critiques pour
> les reprises automatiques, en conservant le fonctionnement et les contrôles actuels.
> Confirme les dates couvertes, les fichiers sauvegardés et leur disponibilité.

Le simple dépôt du PDF dans les sources du projet n'effectue pas l'import dans
GitHub. C'est cette demande d'import, puis sa sauvegarde vérifiée, qui le rend
disponible au producteur. Le nouveau chat doit disposer de l'accès GitHub utilisé
pour ce dépôt. Aucune commande ni choix d'un numéro de semaine n'est demandé à
l'utilisateur : l'assistant lit la couverture et exécute le protocole ci-dessous.

## Protocole de l'assistant d'import

1. Lire les instructions actuelles et les SHA sur GitHub. Garder la candidate
   et les baux des producteurs intacts ; préparer les sources dans un clone
   isolé de main. Installer `pdfplumber` seulement si nécessaire. Si le PDF n'a
   aucun caractère, ajouter `--reference-pdf` (section sur les tracés).
2. Préparer les deux entrées dans un dossier nouveau avec la semaine dérivée
   de la couverture (le changement de mois/année est pris en charge dans le
   format de couverture reconnu) :

```sh
python3 scripts/prepare-telerama-input.py /chemin/magazine.pdf \
  --out-dir /tmp/import-telerama-nouveau --library-file-id IDENTIFIANT_SI_DISPONIBLE
```

3. Lire `summary.json`, contrôler les grilles et les en-têtes des critiques.
   Lire réellement les pages de critique référencées. Renseigner pour chaque
   critique lisible `author`, `review_summary` (paraphrase brève, ≤ 700 caractères),
   `summary_reviewed: true`, `summary_reviewed_at` réel et `summary_basis`.
   Une critique non lue garde son résumé null et son état non revu. Corriger
   explicitement un titre dans `reviewed_title` après lecture de la page,
   sans perdre le titre brut. Ne publier aucun texte d'article ni le PDF.
   En session, écrire ces notes dans `review-notes.json` du dossier de travail
   et les reporter avec `node scripts/editorial-kit.mjs review-notes YYYY-Sxx
   --work W` (`docs/EDITORIAL-KIT.md`). Un en-tête de critique s'arrête au
   premier blanc de plus de 8 pt : une légende ou la colonne voisine sur la
   même ligne n'y est pas collée. Une critique « Pour / Contre » à deux
   appréciations n'a pas de glyphe natif unique : la consigner en avertissement.
4. Valider les rapports avec `validateTeleramaReport` et
   `validateTeleramaEditorial`, puis tester le rapprochement sur le SHA réel
   de la candidate avec `--telerama-report` et `--telerama-editorial`.
   Les preuves locales restent locales jusqu'à leur sauvegarde ; une source
   non reconnue reste un manque explicite. Sans checkpoint initialisé, tester
   `buildProductionPlan` en lecture seule, sans inventer un checkpoint.
5. Sauvegarder les deux rapports sous `data/editorial-inputs/YYYY-Sxx/telerama.json`
   et `telerama-editorial.json` dans une PR normale de sources, depuis main à jour.
   S'il existe déjà un import du même PDF, préserver ses résumés revus et ses
   preuves ; ne le remplacer ni par une extraction différente ni par des résumés
   null. Vérifier les blobs exacts avant de déplacer la branche ; suivre les
   protections/CI ordinaires sans contourner une approbation requise.
6. Confirmer la semaine, les comptes, les limites, le lien de PR et son état
   réel. L'import est disponible au producteur après fusion et synchronisation
   normale de sa candidate sous son propre bail. Aucun nouveau run planifié
   ni changement de cadence n'est nécessaire. Une PR non fusionnée n'est pas
   annoncée comme un import actif.

## Appréciations et critiques séparées

`editorial-telerama-editorial.py` lit les pages quotidiennes de critiques,
distinctes des grilles. Il conserve les marques natives et leur légende :
Hélas, Bof (T), Bien (TT), Très bien (TTT), Bravo (TTTT). Le glyphe et la page
restent tracés. La présence dans ces pages ne vaut pas avis favorable : les
critiques négatives ou réservées restent disponibles.

Le producteur lit automatiquement l'entrée préparée `telerama-editorial.json`
au même SHA exact que les autres données. Le lot expose les critiques par
jour/appréciation comme aide au tri, leurs résumés relus, auteurs et pointeurs.
Il joint `editorial_signals` seulement sur titre et créneau civil exacts ; les
autres critiques restent explicitement à rapprocher. Les décisions enregistrées
et le catalogue ne sont pas réécrits.

Ces avis servent à orienter les choix avec les autres critères éditoriaux.
Ils ne deviennent ni notes IMDb/SensCritique, ni consensus, ni preuves de
diffusion actuelle, ni cartes complètes. Un résumé relu n'est pas une nouvelle
consultation du diffuseur. Une seule rédaction reste une seule source.
`--without-telerama` ignore aussi ce complément éditorial.

## Premières suggestions à partir de S43

La politique `initial_suggestions` donne aux appréciations positives du
magazine fourni pour la bonne semaine la priorité pour amorcer la sélection :
Bravo (TTTT), Très bien (TTT), puis Bien (TT). Lire
`initial_editorial_suggestions` en entier, avec les auteurs, les paraphrases
relues et les pointeurs de page/empreinte. Avant toute shortlist enregistrée,
les avis rapprochés orientent réellement l’ordre initial de la file. Les avis
non rapprochés restent des pistes à investiguer (`investigate_title_and_civil_slot`),
sans transmettre leur critique à un homonyme. Une critique sans résumé reste
à lire ; Bof et Hélas restent des réserves attribuées, sans veto automatique.

Les autres sources complètent les jours, rubriques et découvertes peu couverts,
et permettent de remplacer une piste non adaptée. Les critères éditoriaux,
la passe documentaire et les contrôles des cartes restent applicables. La
présélection définitive est révisable ; les appréciations ne deviennent ni
notes IMDb/SensCritique ni consensus. Télérama ne décide pas automatiquement
du contenu publié.

Après enregistrement d’une shortlist, poursuivre les dossiers choisis et les
lacunes du numéro ; ne pas repartir de zéro ni rouvrir les rejets, reports ou
impasses sur le seul fait qu’un avis est bien noté. S42 conserve sa présélection
en cours. Sans entrée éditoriale valide ou avec `--without-telerama`, la présélection Web continue ; la règle
`web_schedule_evidence` reste applicable.

L’amorce issue d’une entrée Git fournit `shortlist_signal`, prêt à reprendre
dans `shortlist.entries[].signals` après revue, avec
`kind`, `note`, `publisher: "Télérama"`, `source_ref: "sha256:EMPREINTE_PDF"`,
`pdf_page`, `bbox` et `provenance` : `source_sha` Git exact, chemin
`data/editorial-inputs/YYYY-Sxx/telerama-editorial.json` et pointeur
`/reviews/INDEX`. Reprendre les valeurs de l’avis réellement importé, puis
vérifier leur concordance. Aucune URL Web n’est nécessaire pour cette preuve
papier. Une extraction locale doit être importée avant de recevoir une
provenance Git ; la seule conformité du signal ne certifie ni sa lecture, ni
une identité, ni la qualité finale d’une carte.
