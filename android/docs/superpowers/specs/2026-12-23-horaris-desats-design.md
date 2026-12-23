# Horaris desats · disseny

## Què i per què

Tenir diversos programes setmanals desats amb nom («Normal», «Vacances») i canviar de l'un a l'altre des de Caliu. Quan
comencen les vacances es posa un altre horari sense perdre el de sempre ni haver-ne de recordar els trams.

## Abast

- Només l'app d'Android. L'app de macOS no canvia.
- El canvi d'horari és manual.
- Fora de l'abast: dates d'inici o de final, sincronització entre dispositius i canvi des dels widgets o la rajola.

## Restriccions

- El termòstat només guarda un programa: 7 dies de 6 trams, un DP per dia. Els horaris desats viuen al mòbil.
- El programa també es pot canviar des de Smart Life.
- Escriure el programa descarta el canvi temporal de temperatura.
- Just després d'escriure, el núvol pot tornar un moment el valor antic: es dona per bo el que s'ha escrit correctament.
- Les proves es fan amb `FakeThermostatRepository`. No s'escriu al termòstat real sense permís de l'usuari.

## Alternatives

- **A. Selector dins la pantalla «Programa» (triada per l'usuari).** Aprofita l'editor actual. Per canviar d'horari cal
  entrar a «Programa».
- **B. Pantalla «Horaris» a part.** Més clara amb molts horaris, però afegeix un pas cada cop que es vol editar un tram.

## Funcionament

- A dalt de «Programa», un selector diu l'horari que es veu i si és l'actiu. En tocar-lo s'obre un full amb la llista,
  l'opció de desar i, per a cada horari, canviar el nom i eliminar.
- **Desa com a horari:** demana un nom i desa el programa que es veu. No escriu al termòstat. També serveix per crear
  un horari nou a partir d'un altre.
- **Quin és l'actiu:** es compara el programa sencer del termòstat amb els desats. Si no coincideix amb cap, surt
  «Programa sense desar», que és també el que es veu el primer cop.
- **Veure o editar un horari no actiu:** «Desa» només el guarda al mòbil.
- **Editar l'actiu:** «Desa» escriu al termòstat els dies modificats i, si han anat bé tots, actualitza l'horari desat.
- **Editar un programa sense desar:** «Desa» escriu al termòstat, com ara.
- **Activa:** demana confirmació i escriu només els dies diferents dels del termòstat. Si el programa del termòstat no
  està desat, la confirmació avisa que es perdrà i ofereix desar-lo abans. Si falla algun dia, s'avisa, l'horari no es
  dona per actiu i es pot reintentar.
- Canviar d'horari amb canvis sense desar demana si es volen descartar.
- L'horari actiu no es pot eliminar. Els noms no poden ser buits ni repetits.

## Decisions tècniques (de Claude)

- **Identitat i contingut van separats.** L'usuari va proposar un hash del programa com a ID. La comparació del contingut
  sencer es manté per detectar l'actiu, però l'ID és fix: un hash canviaria a cada edició, i un horari acabat de copiar
  tindria el mateix que l'original. Es comparen els trams directament, que equival al hash i no pot tenir col·lisions.
- Si dos horaris tenen el mateix contingut, l'actiu és l'últim que es va activar.
- Es desen a DataStore, serialitzats amb kotlinx.serialization, i entren a la còpia de seguretat d'Android.
- Textos en anglès i en català. Tests JVM del magatzem i del ViewModel, i captures dels estats nous.

## A criteri de qui ho implementi

L'aspecte exacte del selector i del full, dins dels components i el tema de `:designsystem`, i els textos finals.
