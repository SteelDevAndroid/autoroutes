"""Extraction des fixtures DATEX II de collector/src/test/resources/datex2 (phase 4, étape 1).

Les éléments retenus sont recopiés octet pour octet depuis les documents téléchargés : seul le choix des éléments
est fait ici, jamais leur contenu. Les documents source ne sont pas versionnés (taille, rétention des flux).

Usage : python3 scripts/trafic/extraire_fixtures.py SORTIE QTV.xml REFDIR.csv EVT_UNITAIRE.xml EVT_CONTENT.xml TRAFICOLOR.xml
"""
import re, sys, os
OUT, QTV, REF, EVT1, EVTC, TC = sys.argv[1:7]
def write(rel, s):
    p=os.path.join(OUT,rel); os.makedirs(os.path.dirname(p),exist_ok=True); open(p,'w',encoding='utf-8',newline='').write(s); print(rel,len(s.encode()))
def cut(t, tag, pick):
    blocks=list(re.finditer(r'[ \t]*<(?:\w+:)?%s\b.*?</(?:\w+:)?%s>\s*'%(tag,tag),t,re.S))
    head=t[:blocks[0].start()]; tail=t[blocks[-1].end():]
    chosen=[b.group(0) for i,b in enumerate(blocks) if pick(i,b.group(0))]
    return head+''.join(chosen)+tail, [b.group(0) for b in blocks]
# QTV-DIR : cas normaux et cas « numberOfInputValuesUsed=0 »
t=open(QTV,encoding='utf-8').read()
want={}
def cls(b):
    out=[]
    for kind,val in re.findall(r'<(vehicleFlow|averageVehicleSpeed) numberOfInputValuesUsed="(\d+)"',b):
        v=re.search(r'<%s[^>]*>\s*<(?:vehicleFlowRate|speed)>([^<]+)<'%kind,b).group(1)
        out.append((kind,'n0' if val=='0' else 'n+', 'v0' if float(v)==0 else 'v+'))
    return tuple(sorted(out))
seen={}; keep=set()
_,blocks=cut(t,'siteMeasurements',lambda i,b:False)
for i,b in enumerate(blocks):
    c=cls(b)
    if seen.get(c,0)<2: seen[c]=seen.get(c,0)+1; keep.add(i)
x,_=cut(t,'siteMeasurements',lambda i,b: i in keep)
ids=set(re.findall(r'measurementSiteReference[^>]*id="([^"]+)"',x))
write('qtv-dir/qtvDir-extrait.xml',x)
# Référentiel : lignes des stations retenues + quelques lignes à 19 champs de chaque forme
lines=open(REF,encoding='utf-8',newline='').read().splitlines(True)
sel=[lines[0]]+[l for l in lines[1:] if l.split(';')[0] in ids]
write('qtv-dir/refDir-extrait.csv',''.join(sel))
# Événementiel : un fichier unitaire entier, et un extrait de l'agrégat (un enregistrement par type rencontré)
write('evenementiel-dir/'+os.path.basename(EVT1).replace('evt-','situation-'),open(EVT1,encoding='utf-8').read())
t=open(EVTC,encoding='utf-8').read()
_,sits=cut(t,'situation',lambda i,b:False)
types=set(); keep=set()
for i,b in sorted(enumerate(sits),key=lambda p:len(p[1])):
    ty=set(re.findall(r'situationRecord xsi:type="(?:\w+:)?(\w+)"',b))
    if ty-types: keep.add(i); types.update(ty)
x,_=cut(t,'situation',lambda i,b:i in keep)
write('evenementiel-dir/content-extrait.xml',x); print('types',sorted(types))
# Traficolor Lyon : statuts rencontrés, dont l'horodatage 1970 et « unknown »
t=open(TC,encoding='utf-8').read()
_,b2=cut(t,'siteMeasurements',lambda i,b:False)
seen={}; keep=set()
for i,b in enumerate(b2):
    st=re.search(r'trafficStatusValue>(\w+)<',b).group(1); epoch='1970' in b
    k=(st,epoch)
    if seen.get(k,0)<2: seen[k]=seen.get(k,0)+1; keep.add(i)
x,_=cut(t,'siteMeasurements',lambda i,b:i in keep)
write('traficolor-dir/TraficLyon-extrait.xml',x)
