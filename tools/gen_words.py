import re
EN_TOP = """the be to of and a in that have i it for not on with he as you do at this but his by from they we say her she or an will my one all would there their what so up out if about who get which go me when make can like time no just him know take people into year your good some could them see other than then now look only come its over think also back after use two how our work first well way even new want because any these give day most us is was are has had were been did said made went got am i'm don't it's can't i'll i've you're that's what's let's isn't didn't doesn't won't wasn't thanks thank please yes yeah ok okay hey hi hello sorry love great nice sure maybe really very much more here where why tomorrow today tonight morning night later soon home help need call text send meet see talk tell ask find feel try leave put mean keep start show hear play run move live believe hold bring happen write sit stand lose pay meet include continue set learn change lead understand watch follow stop create speak read spend grow open walk win offer remember consider appear buy wait serve die send expect build stay fall cut reach kill remain suggest raise pass sell require report decide pull something nothing everything anything someone everyone anyone always never sometimes often still already again too though while before since until around through during without between under thing things man woman child world life hand part place case week company system program question government number point home water room mother father friend friends family money car phone house school job game food coffee dinner lunch breakfast party weekend monday tuesday wednesday thursday friday saturday sunday january february march april may june july august september october november december happy birthday congrats awesome cool fine bad best better big small long little old young right wrong same different important next last early late hard easy free able sure real whole own"""
DA_TOP = """og i at det er en til på som de med han af for ikke der var jeg sig men et har om vi min havde ham hun nu over da fra du ud sin dem os op man hans hvor eller hvad skal selv her alle vil blev kunne ind når være dog noget ville jo deres efter ned skulle denne end dette mit også under have dig anden hende mine alt meget sit sine vor mod disse hvis din nogle hos blive mig erhverve hej hejsa tak godmorgen godnat ja nej okay måske godt god dag i dag i morgen i går nat morgen aften weekend mandag tirsdag onsdag torsdag fredag lørdag søndag januar februar marts april maj juni juli august september oktober november december kom komme kommer kan ved skal skulle vil ville må måtte gøre gør gjorde lave laver lavede se ser så sige siger sagde gå går gik tage tager tog give giver gav få får fik finde finder fandt tænke tænker tror vide ved vidste synes hjem hjemme arbejde arbejder skole bil hus mad kaffe tid år uge måned penge ven venner familie mor far bror søster kæreste barn børn tillykke fødselsdag elsker elsker kærlighed undskyld velkommen hvordan hvorfor hvornår hvem hvilken hvilke lidt meget mere mest bedre bedst stor større lille mindre ny nye gammel gamle rigtig rigtigt forkert snart senere tidligt sent altid aldrig nogle gange stadig allerede igen også bare lige helt rigtig vel jo nok sammen alene ringe ringer skrive skriver sende sender møde mødes snakke snakker spise spiser drikke drikker sove sover køre kører betale vente venter hjælpe hjælper glad træt syg sjov fedt super perfekt fint dejligt dejlig tusind kram knus vi ses hilsen mvh venlig hilsen"""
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
with open('android/app/src/main/assets/words_da.txt','w') as f:
    for w,c in sorted(d.items(), key=lambda kv:-kv[1]): f.write(f"{w}\t{c}\n")
import shutil
for l in ('en','da'): shutil.copy(f'android/app/src/main/assets/words_{l}.txt', f'ios/Keyboard/Resources/words_{l}.txt')
print(len(freq),len(d))
