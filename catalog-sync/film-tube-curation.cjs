'use strict';

// Applied only to the public Film Tube projection, never written to ma-films.
const {build} = require('./public.cjs');
const project = 'film-tube-c775a03cb9f55c';

// Document ID + original YouTube ID. A subsequent source edit in the CMS wins.
// Each replacement was checked against title, runtime and public YouTube metadata.
const corrections = new Map([
    ['1515:Y2P0UHAvmJk', ['IPSBE9H_LGc','1:51:19']],
    ['695:apWVyw5bONQ', ['OzS6OXQ6x8M','2:03:27','Три метра над уровнем неба 2: Я тебя хочу (2012, Испания)']],
    ['828:avtBop0HcNI', ['mOKAAT6HIsc','2:01:24']],
    ['950:iqlEQhWHPno', ['Ykxk2dZfPAc','1:28:55']],
    ['1078:hGhvzyu15Ng', ['wk2Qp66sPn0','2:07:26']],
    ['667:q9-d8aOvQTg', ['b78YckeCV1I','2:01:36']],
    ['1242:blBAEjsfUeo', ['zZyN2ZfzY1s','2:30:12']],
    ['715:TPR5Jt1cJFU', ['hkL6C86dYVo','1:41:48','Кто я (2014, Германия)']]
]);

// Repeated metadata errors and no usable watch page at review time. No automatic
// takedowns on transient failures, and no removal of non-embeddable watch pages.
const hold = new Set([
    '505:eVj0Kii7dJs','943:ea6VJ7iTM50','963:eGYZxzIBTEs','1197:S33eZPybx20',
    '833:KHe95piNJHk','1468:VaVLZrczr00','1508:ZLVfABELxqo'
]);

// Stable ID for each reviewed repeated video. Avoid letting view count changes
// switch saved items around. Keep an alternate if the primary leaves the catalog.
const keep = new Map([
    ['6MISYeF0t_8','222'],['u7bhTHTeUDM','351'],['lTz5s9elwnc','98'],
    ['_O-gMa3n4JQ','366'],['gd9B259sd4U','514'],['ZTpY1tG_Ycg','517'],
    ['6qozkqokVJE','842'],['KnGQOVeWYpI','86'],['g9aKqKg9gxc','518'],
    ['ym4aweyZ2Ho','254'],['CAmutgZ_rFs','149'],['mf6KdVjmtWk','89'],
    ['wd6LnQm9HPo','822'],['SfqvJKuOgHk','958'],['cDeuehg4jE8','228'],
    ['gm76JN3gHG8','723'],['g-Vt-WkYEtQ','300'],['I4ILkaU0Mzk','373'],
    ['m7gFT-wMo9E','420'],['8hyPCR96tBA','566'],['Wt6XqAw5FY0','390'],
    ['JARKwe796ls','181'],['iho4LfHwdf4','510'],['4Ch6vdD3D2A','262'],
    ['TPR5Jt1cJFU','652']
]);

function curate(input, target) {
    if (target !== project) return input;
    // Normalize first. Hidden, unpublished and invalid records must never return.
    const {manifest,files} = build(input);
    const bySource = new Map(), movies = [];
    for (const bytes of files.values()) {
        for (const item of JSON.parse(bytes)) {
            if (item.type !== 'youtube') { movies.push(item); continue; }
            const pair = item.vid + ':' + item.video_id;
            if (hold.has(pair)) continue;
            const change = corrections.get(pair);
            if (change) {
                const [id,duration,title] = change;
                item.video_id = id;
                item.url = 'https://www.youtube.com/watch?v=' + id;
                item.duration = duration;
                if (title) item.title = title;
                delete item.thumbnail;
            }
            const id = item.video_id;
            const prior = bySource.get(id);
            const primary = keep.get(id);
            if (!prior || item.vid === primary || (prior.vid !== primary && item.vid < prior.vid))
                bySource.set(id, item);
        }
    }
    movies.push(...bySource.values());
    if (!movies.length) throw Error('Refusing empty Film Tube catalog');
    return {categories:manifest.categories, movies};
}
module.exports = {curate};
