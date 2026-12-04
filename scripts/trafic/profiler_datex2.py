"""Profil d'un document DATEX II 2.x téléchargé : espaces de noms, types xsi, horodatages et valeurs (phase 4, étape 1).

Usage : python3 scripts/trafic/profiler_datex2.py DOCUMENT.xml measured|situation
Sans dépendance ; lit le document en entier (les agrégats publiés font quelques Mo).
"""
import sys, collections, xml.etree.ElementTree as ET, csv, re
XSI='{http://www.w3.org/2001/XMLSchema-instance}type'
def loc(t): return t.split('}')[-1]
def profile(path):
    tree=ET.parse(path); root=tree.getroot()
    tags=collections.Counter(); types=collections.Counter(); attrs=collections.Counter()
    for el in root.iter():
        tags[loc(el.tag)]+=1
        if XSI in el.attrib: types[(loc(el.tag),el.attrib[XSI])]+=1
    ns=set(re.findall(r'xmlns(?::\w+)?="([^"]+)"', open(path,encoding='utf-8',errors='ignore').read(4000)))
    m=re.search(r'schemaLocation="[^"]*?(\S+\.xsd)', open(path,encoding='utf-8',errors='ignore').read(4000))
    print('namespaces',sorted(ns),'xsd',m.group(1) if m else None)
    print('modelBaseVersion', [el.attrib.get('modelBaseVersion') for el in root.iter() if loc(el.tag)=='d2LogicalModel'][:1])
    print('xsi:types', types.most_common(40))
    return root, tags
p=sys.argv[1]; kind=sys.argv[2]
root,tags=profile(p)
if kind=='measured':
    sm=[e for e in root.iter() if loc(e.tag)=='siteMeasurements']
    print('siteMeasurements',len(sm))
    times=collections.Counter(); ids=set(); kinds=collections.Counter(); nvals=collections.Counter()
    for s in sm:
        for e in s:
            if loc(e.tag)=='measurementSiteReference': ids.add(e.attrib.get('id'))
            if loc(e.tag)=='measurementTimeDefault': times[e.text]+=1
        for e in s.iter():
            if loc(e.tag) in ('vehicleFlowRate','percentage','speed','trafficStatusValue','duration'):
                kinds[loc(e.tag)]+=1
            if loc(e.tag)=='averageVehicleSpeed' or loc(e.tag)=='vehicleFlow' or loc(e.tag)=='occupancy':
                nvals[(loc(e.tag),e.attrib.get('numberOfInputValuesUsed'))]+=1
    print('distinct sites',len(ids)); print('measurementTimeDefault top',times.most_common(6), 'distinct',len(times))
    print('value elements',kinds); print('numberOfInputValuesUsed sample',nvals.most_common(10))
    print('tags of interest',{k:tags[k] for k in tags if k in ('dataError','measurementOrCalculationTime','period','vehicleCharacteristics','measurementEquipmentTypeUsed','specificLane','direction')})
if kind=='situation':
    sit=[e for e in root.iter() if loc(e.tag)=='situation']
    rec=[e for e in root.iter() if loc(e.tag)=='situationRecord']
    print('situations',len(sit),'records',len(rec))
    print('record types',collections.Counter(r.attrib.get(XSI) for r in rec).most_common())
    print('severity',collections.Counter((e.text) for e in root.iter() if loc(e.tag)=='overallSeverity'))
    print('loc types',collections.Counter(e.attrib.get(XSI) for e in root.iter() if loc(e.tag) in ('groupOfLocations','locationContainedInItinerary','location')).most_common())
    print('validityStatus',collections.Counter(e.text for e in root.iter() if loc(e.tag)=='validityStatus'))
    print('has alertC',tags['alertCPoint']+tags['alertCLinear'],'tpeg',tags['tpegPointLocation']+tags['tpegLinearLocation'],'pointCoordinates',tags['pointCoordinates'],'gml posList',tags['posList'], 'linearExtension',tags['linearExtension'],'roadNumber',tags['roadNumber'])
