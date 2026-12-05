import re
EN_TOP = """the be to of and a in that have i it for not on with he as you do at this but his by from they we say her she or an will my one all would there their what so up out if about who get which go me when make can like time no just him know take people into year your good some could them see other than then now look only come its over think also back after use two how our work first well way even new want because any these give day most us is was are has had were been did said made went got am i'm don't it's can't i'll i've you're that's what's let's isn't didn't doesn't won't wasn't thanks thank please yes yeah ok okay hey hi hello sorry love great nice sure maybe really very much more here where why tomorrow today tonight morning night later soon home help need call text send meet see talk tell ask find feel try leave put mean keep start show hear play run move live believe hold bring happen write sit stand lose pay meet include continue set learn change lead understand watch follow stop create speak read spend grow open walk win offer remember consider appear buy wait serve die send expect build stay fall cut reach kill remain suggest raise pass sell require report decide pull something nothing everything anything someone everyone anyone always never sometimes often still already again too though while before since until around through during without between under thing things man woman child world life hand part place case week company system program question government number point home water room mother father friend friends family money car phone house school job game food coffee dinner lunch breakfast party weekend monday tuesday wednesday thursday friday saturday sunday january february march april may june july august september october november december happy birthday congrats awesome cool fine bad best better big small long little old young right wrong same different important next last early late hard easy free able sure real whole own"""
DA_TOP = """og i at det er en til på som de med han af for ikke der var jeg sig men et har om vi min havde ham hun nu over da fra du ud sin dem os op man hans hvor eller hvad skal selv her alle vil blev kunne ind når være dog noget ville jo deres efter ned skulle denne end dette mit også under have dig anden hende mine alt meget sit sine vor mod disse hvis din nogle hos blive mig erhverve hej hejsa tak godmorgen godnat ja nej okay måske godt god dag i dag i morgen i går nat morgen aften weekend mandag tirsdag onsdag torsdag fredag lørdag søndag januar februar marts april maj juni juli august september oktober november december kom komme kommer kan ved skal skulle vil ville må måtte gøre gør gjorde lave laver lavede se ser så sige siger sagde gå går gik tage tager tog give giver gav få får fik finde finder fandt tænke tænker tror vide ved vidste synes hjem hjemme arbejde arbejder skole bil hus mad kaffe tid år uge måned penge ven venner familie mor far bror søster kæreste barn børn tillykke fødselsdag elsker elsker kærlighed undskyld velkommen hvordan hvorfor hvornår hvem hvilken hvilke lidt meget mere mest bedre bedst stor større lille mindre ny nye gammel gamle rigtig rigtigt forkert snart senere tidligt sent altid aldrig nogle gange stadig allerede igen også bare lige helt rigtig vel jo nok sammen alene ringe ringer skrive skriver sende sender møde mødes snakke snakker spise spiser drikke drikker sove sover køre kører betale vente venter hjælpe hjælper glad træt syg sjov fedt super perfekt fint dejligt dejlig tusind kram knus vi ses hilsen mvh venlig hilsen"""

DA_MORE = """
af alle allerede alligevel altså andre andet anden angående ansigt arbejde arbejdet arbejdsplads aften aftenen aftensmad aldrig alene altid april august bad bade bag bange bank barn barnet bare bede bedre bedste befinder begge begynde begyndte behøver bekymre bekymret bemærke ben benzin besked beskeden bestemt bestille bestilt besøg besøge betyder bil bilen biler bilerne billede billeder billedet billet billig bjerg blev blive bliver blå bog bogen bold bord bordet bor borte bort brev bror broren brug bruge bruger brugt bryllup bukser by byen bygge både båd da dag dagen dage dagene dagligt damer dansk danske danmark datter de dejlig dejligt del dele dem den denne dengang der derefter derfor derhjemme derovre dernede deroppe dertil desværre dig din dine dit dog dreng drenge drikke drømme du dyr dyrt dør døren efter efterhånden egentlig eksempel eller ellers elske elsker en end endelig ene engang engelsk enig ens er et ferie ferien film filmen fin fine fint fire fisk flere flest flot flotte flyve folk for forbi fordi forkert forleden form forsøge forstå forstår fortælle fortæller fortsat forældre fra frem fremad fri fridag frisk frokost fryser fuld fyldt fødselsdag følelse føle føler før først først få får gade gaden gammel gang gange gave gaver gem gerne give giver glad glade glemme glemt god gode godt grine grund gul gå går gået hal halv han hans har have haven havde hed hedder hej hel hele heller helt hende hendes her herinde herude hilsen himlen hjem hjemme hjælp hjælpe hold holde hos hoved hun hund hunden hurtigt hus huset hvad hvem hver hverandre hvert hvilken hvis hvor hvordan hvorfor hvornår hygge hyggelig hyggeligt hånd høre hører i idag idé ideen igen ikke ind inde inden indtil intet is ja jakke jeg jer jeres jo jul julen juleaften jo kaffe kage kalde kalder kan kat katten kende kender kirke klar klare klokken klæder knap kold koldt komme kommer kommet kone kort kost koste koster kram kun kunne kvinde kæreste køb købe køber købt køkken køre kører kørt lad lade land lang lange langt langsom lav lave laver lavet lege leger lejlighed let lev leve lever lide lidt lige ligesom ligge ligger lille lige lukke lys lyst lytte lære lærer læse læser længe længere løbe løber mad maden mail man mand manden mange med meget meldte men mener mennesker mens mere mest mig min mine minut minutter mit mobil mod moden mor moren morgen morgenmad morsomt mulig muligt musik mæt mødes møde måde måned måneder måske nat natten ned nej nemt net nogen noget nogle nok nu ny nye nyt nytår nær næste næsten nød oh også om omkring op oppe ord orden os ost over ovre pas passe penge pige piger plads plan planer pris problem prøve prøver på rejse rejser rigtig rigtigt ringe ringer rolig rundt rød sagde sammen sand se seng sent ser ses sidde sidder side sidste sig sige siger sikker sin sine sit sjov sjovt skal skat skole skolen skrive skriver skulle sky slags slet slut slutte små snak snakke snart sne sol solen som sommer sommerferie sove sover spil spille spiller spise spiser spørge spørgsmål stadig stand stille stor store stort strand stykke stå står sukker sulten svar svare svært syg synes så søde søn sønnen søster tag tage tager taget tak tale taler tanke telefon tid tidligt til tilbage tillykke time timer ting tit to tog tom tror træt tur turen tusind tv tæt tænke tænker tøj under undskyld uge ugen uger ung unge ved vej vejen vejret vel velkommen ven venner venter verden vi vide vil ville vinter vist vær være værelse været weekend weekenden år året æble ønske ønsker øl øre øjeblik
"""

def expand(base, flags):
    out={base}
    if 'S' in flags:
        if re.search(r'(s|x|z|ch|sh)$',base): out.add(base+'es')
        elif re.search(r'[^aeiou]y$',base): out.add(base[:-1]+'ies')
        else: out.add(base+'s')
    if 'D' in flags:
        if base.endswith('e'): out.add(base+'d')
        elif re.search(r'[^aeiou]y$',base): out.add(base[:-1]+'ied')
        else: out.add(base+'ed')
    if 'G' in flags:
        out.add((base[:-1] if base.endswith('e') and not base.endswith('ee') else base)+'ing')
    return out
freq={}
toks=EN_TOP.split()
for i,w in enumerate(toks):
    freq.setdefault(w, max(255-i//3,120))
for l in open('/usr/share/hunspell/en_US.dic',encoding='latin-1').read().split('\n')[1:]:
    if not l.strip(): continue
    w,_,fl=l.partition('/')
    w=w.strip()
    if not (w.isalpha() and w.islower() and 1<len(w)<17): continue
    for x in expand(w,fl):
        freq.setdefault(x, 20 if len(x)<9 else 10)
for one in ['a','i']: freq[one]=255
with open('android/app/src/main/assets/words_en.txt','w') as f:
    for w,c in sorted(freq.items(), key=lambda kv:-kv[1]): f.write(f"{w}\t{c}\n")
d={}
for i,w in enumerate(DA_TOP.split()):
    d.setdefault(w,max(255-i//3,120))
for w in DA_MORE.split():
    d.setdefault(w,100)
with open('android/app/src/main/assets/words_da.txt','w') as f:
    for w,c in sorted(d.items(), key=lambda kv:-kv[1]): f.write(f"{w}\t{c}\n")
import shutil
for l in ('en','da'): shutil.copy(f'android/app/src/main/assets/words_{l}.txt', f'ios/Keyboard/Resources/words_{l}.txt')
print(len(freq),len(d))
