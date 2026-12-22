# Vision Evolution LAB213 — checkpoint operativo
Base LAB212 9fc42d85cf3db1221875d3204045dc5bd0949dbd, satellite R42 3411f03cb12b375b3efa701eef48185cd0e77c15. Ramo isolato; main, firma e pacchetto Android invariati.
- Prima iterazione a8d620266a3c703308d49bb3b1c802571177b08f: APK TV e mobile compilati, Scudo360 PASS, verifica finale FAIL sul nome precedente. Nessuna pubblicazione.
- Iterazione successiva: controllo esatto del nuovo nome per LAB213; sezione Aggiornamenti con controllo periodico di soli metadati GitHub; intervallo anni dinamico; preferenza dei trailer YouTube in italiano (ripiego altra lingua).
- Criterio Bruno: funzioni comuni, comportamento migliore di CineSearch; funzioni esclusive Vision da mantenere. CineSearch efcbfe5a6a1f9c3bbd87df21fd89553be37e2896 AGPL-3.0, Visionflix Apache-2.0: implementazioni originali compatibili, non copia indiscriminata.
- Vincolo aggiornato: UI italiana; film e serie esclusivamente audio italiano verificato, nessuna presunzione basata sul paese o sulla traduzione della scheda; TV live senza restrizione linguistica; trailer italiano prioritario e lingua straniera solo ripiego.
- Restano da verificare: filtro rigoroso su fonti autorizzate, ricerca e paginazione dei cataloghi autorizzati, locandine e schede, canali TV e guide autorizzati, compatibilità fisica TV/mobile, collaudo complessivo e consegna. Nessun nuovo dominio o motore di fonti non autorizzate.

- Iterazione 91e412f75dcd4a6d9773efd6b0fead9de04b6eb4: collaudo 51032746729 PASS, Scudo360 PASS, APK TV e mobile compilati, firma e nome verificati; solo artefatti temporanei, canale Downloader non aggiornato.
- Gruppo tre: marchio originario Verlezza Vision all'avvio, sfondo nero uniforme, animazione leggera su TV e mobile; interfaccia italiana e traduzioni mancanti; intervallo anni TV allineato al mobile.
- Bruno ha scelto di tenere separata la verifica delle fonti; nessun trasferimento indiscriminato. Preferenza futura per home catalogo metadati con accesso separato alle fonti autorizzate.

- Iterazione d7fc0e13ac0a4d68d38ccf4abdf9e53ee3dbfcb2: collaudo 51043600138 PASS con Scudo360, APK TV e mobile compilati. Il logo e la lingua restano da verificare fisicamente.
- Gruppo quattro: opzione audio italiano obbligatoria in ricerca, serie senza prova audio italiana escluse (nessuna nuova interrogazione dei provider), TV live non sottoposta al filtro; schede arricchite solo con metadati corrispondenti TMDb, senza alterare identità, cronologia o fonti di riproduzione. Prove JVM per lingua ed identità metadati.
- Limite noto: le serie prive di prova audio memorizzata restano fuori dalla ricerca, anche se potrebbero avere doppiaggio italiano. Non promettere cataloghi completi o riproduzione verificata.
- Fonte/aggiornamento domini e adattatori specifici rimangono esclusi per decisione di questa fase.

- Quinto gruppo: apertura TV verso la home della fonte già selezionata senza la schermata di scelta nel backstack; menu Fonti per scegliere manualmente. Guida TV da documento XMLTV locale, senza feed remoti o riproduzione, con parser limitato e test anti-entità esterne. Riferimento delle novità CineSearch aggiornato al commit effettivamente esaminato, non marcato come importazione integrale.
- La guida non contiene alcun elenco o indirizzo precompilato. Una guida automatica collegata a servizi esterni richiederà una sorgente ufficiale identificata. La home generale con aggregazione di sorgenti specifiche e cataloghi completi non è certificata: nessun motore di fonti sostituito.

## Sesto pacchetto (richieste grafiche aggiunte)
- Home TV: sfondo uniforme; locandine arrotondate; altezza TV regolabile (200–280 dp, predefinita 220).
- Anteprima YouTube incorporata nelle righe TV: dopo un ritardo regolabile 1000–8000 ms (3000 predefinito), allargamento di due celle compresa la spaziatura; animazione 250 ms e arresto alla perdita del focus. Audio attivo di default. Fine video: chiudi o seleziona successiva, configurabile. Il lettore rispetta le proporzioni e i controlli ufficiali; non si tagliano video o controlli YouTube.
- Filtri TV: icone vettoriali coerenti, etichette al focus, scelta degli anni per decennio e singolo anno.
- Nessuna modifica ai motori dei provider; nessuna nuova fonte. Quinto pacchetto: [run 51052391018](https://github.com/Br174/Visionflix/actions/runs/51052391018), Scudo360, firme e build TV/mobile riuscite. Test del sesto e prova su TV fisica da completare.

## Consegna LAB TV su Downloader
Il 22 dicembre Bruno ha chiesto esplicitamente di aggiornare il canale di prova esistente 6920196 alla nuova LAB213. Autorizzazione limitata al ramo esatto LAB213, senza modifica app/provider, MAIN, MADRE, vecchi codici o firma. Pubblicazione subordinata a nuova build firmata, Scudo360, artefatti TV/mobile/ZIP, prerelease immutabile e controllo checksum della URL pubblica. Il collaudo TV reale rimane a carico del dispositivo.

## Collaudo TV reale: correzioni dell’anteprima
Bruno ha verificato la build 640 (1.7.711) sulla TV: la Home riproduce le anteprime, ma due celle sono troppo strette e la griglia Film non si espande. Correzione: tre celle esatte e ancoraggio a destra, a sinistra per le ultime due posizioni; estensione alle locandine Film/Serie/Preferiti/Cerca, preservando la posizione e l’ordine della griglia. Bordo bianco arrotondato; durante la preview, niente data/titolo e controlli ufficiali del lettore impostati a 0. Audio e sottotitoli configurabili. Scelta trailer da richiesta TMDb italiana dedicata prima delle alternative; non si associano titoli e anni discordanti. OK dalla preview apre la scheda, anche nel gruppo Continua a guardare. Nessuna modifica ai provider, firma, MAIN o MADRE. Nuova verifica reale TV necessaria.

- Carosello in alto: illustrazione indipendente sul lato destro; titolo 34sp fino a due righe, trama a sinistra. Trailer integrato nella stessa area se il pulsante del carosello mantiene il focus. La home sottostante resta con sfondo uniforme e l'ordine dei contenuti non cambia.

## Correzione della revisione
Run 455 fermato dalla compilazione Kotlin: le date di TMDb sono stringhe ISO, non Calendar. Estrazione anno corretta prima di confrontare identità. Regola finale confermata: larghezza di tre celle anche con solo un titolo; per prime due posizioni apertura a destra, centrali dal centro, ultime due a sinistra. Nessun test rimosso; ripetere Scudo360 completo e consegna sul Downloader.

- Dopo il collaudo TV reale della 1.7.713, Bruno ha chiesto di usare tutta l'altezza della scheda (compresi gli spazi di titolo e anno) per il trailer. Correggiamo solo geometria, senza cambiare ritardo, precaricamento o avvio. Il lettore YouTube rimane visibile durante la riproduzione e con la sua grafica obbligatoria; controlli già disattivati.

- Cornici uniformi con l'accento già usato nella Home (colorAccent del tema), 10dp contro 8dp, filetto interno sottile esterno alla superficie YouTube. Durante l'espansione si mantiene la cornice e l'immagine statica, senza riproduzione anticipata. Nessun bordo nel carosello superiore.

- Ulteriore rifinitura richiesta da Bruno: nelle griglie verticali e ai bordi delle righe, i vicini non vengono nascosti. I singoli elementi si spostano progressivamente verso l’esterno mentre cresce il riquadro a tre celle; al movimento del telecomando si ripristinano prima le posizioni reali per non alterare il focus. La locandina selezionata è l’unica sostituita dall’anteprima. Animazione leggermente più lenta (380 ms). Nessuna modifica alle sorgenti.

- Schema grafico TV scelto da Bruno: fondale delle schermate di catalogo blu notte #141C25; schede con fascia grigio #292C30; al focus fascia quasi bianca con testo scuro e filetto del colore accent già usato dalla Home. Gli angoli superiori dell'immagine e quelli inferiori della scheda coincidono. Durante l'anteprima resta la cornice accentata e scompaiono i dettagli. Non cambiano tempi, motori, sorgenti, tema scelto dall’utente fuori dai cataloghi o il flusso di riproduzione.

- Barra laterale TV blu notte leggermente più chiara (#1C2733), con gli stessi colori di icone e focus del tema.

- Rifinitura dopo prova TV build 645 e confronto grafico approvato: fascia schede dello stesso blu della barra laterale (#1C2733), solo tipo e anno in blu-grigio #8196AA, in selezione avio medio #48667A con testo bianco (variante A approvata). Titoli conservati nelle immagini, descrizioni accessibili e schede complete. Filetto avio coordinato 3dp, angoli 12dp, rifinitura interna più ampia esterna al player. Otto filtri con vettori geometrici centrati e tinta blu-grigio; etichette al focus invariate. Nessuna modifica alle sorgenti, canali TV, tempi, né ai flussi di riproduzione.

- Carosello B approvato: immagine statica leggermente più grande con dissolvenza su quattro margini (10% per lato, blu notte #141C25, nessun bordo); cinque indicatori leggermente più in basso. Durante la riproduzione il lettore YouTube ufficiale rimane interamente visibile, senza maschere sopra il player: la dissolvenza continua soltanto sull'illustrazione che lo circonda. SmartTube resta un lettore esterno per il trailer grande; nessuna integrazione nel riquadro automatico.

- Bruno ha approvato i colori A e carosello B, con due precisazioni: sagoma delle schede, altezza del vecchio fascione, proporzioni e larghezza del trailer a tre locandine devono restare identiche alla build 645. I vecchi campi invisibili conservano le misure; un solo testo 12sp centrato mostra tipo/anno; per TV senza data solo TV, per cartone/anime il tipo è indicato quando disponibile dai metadati, senza ricavarlo da sorgenti esterne o indovinarlo. Indicatori allineati al centro dell'immagine grande, subito sotto la sfumatura e prima del gruppo Continua a guardare.

- Correzione richiesta dopo prova su TV: filtro audio non più imposto al reset o su tutti i risultati; nuovo stato neutro predefinito Tutti, scelta Lingua originale (ripristina il comportamento non vincolato all'italiano), Audio italiano verificato soltanto quando selezionato. Migrazione della vecchia preferenza forzata verso Tutti; i filtri di paese, anno e genere restano indipendenti. La verifica audio usa evidenze già dichiarate e memorizzate, non indovina la lingua dal titolo o paese e non risolve video mentre si consultano i cataloghi. Il risultato neutro evita il blocco, ma nessun collaudo di sorgenti è stato effettuato. Da ultima locandina DPAD destra salta direttamente a Cerca film e serie TV, senza freccia intermedia; sinistra e ritorno alla riga invariati. Test offline aggiunti senza modificare motori/sorgenti.

- Run 461: prove cumulative JVM e Scudo360 Quality superate. Il successivo controllo di compatibilità LAB184 esigeva ancora l'unica lingua italiana; la revisione autorizzata aggiorna quel controllo a tre scelte, con prove JUnit obbligatorie per modalità neutra, italiano verificato e ritorno diretto a Cerca. Le verifiche audio restrittive rimangono in vigore quando Italiano verificato è selezionato. Nessuna modifica applicativa ulteriore; ripetere tutte le prove, firme, compilazioni e pubblicazione LAB.
