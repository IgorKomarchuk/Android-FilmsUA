'use strict';
// Only these public switches and limits can cross the signed catalog boundary.
const flags=['ads_enabled','app_open_enabled','banner_enabled','native_enabled','interstitial_enabled'];
const limits=['interstitial_every_clicks','interstitial_min_seconds','max_interstitial_per_session',
    'native_main_section_interval','native_recommended_index','app_open_min_seconds'];
const names=[...flags,...limits];
function validateAds(input) {
    if(!input || typeof input.ads_enabled!=='boolean' || Object.keys(input).some(k=>!names.includes(k)))
        throw Error('Unexpected public ad settings');
    const output={};
    for(const k of names) {
        if(!Object.hasOwn(input,k)) continue;
        const v=input[k];
        if(flags.includes(k) ? typeof v!=='boolean' : !(Number.isSafeInteger(v)&&v>=0&&v<=2147483647))
            throw Error('Invalid public ad setting');
        output[k]=v;
    }
    return output;
}
async function readAds(request=fetch) {
    const url='https://firestore.googleapis.com/v1/projects/ma-films/databases/(default)/documents/settings/config?'+
        names.map(k=>'mask.fieldPaths=ads.'+k).join('&');
    const response=await request(url,{redirect:'error',signal:AbortSignal.timeout(20000)});
    if(response.status===404) return {ads_enabled:false};
    if(!response.ok) throw Error('Public ad configuration unavailable');
    const fields=(await response.json()).fields?.ads?.mapValue?.fields;
    if(!fields || typeof fields.ads_enabled?.booleanValue!=='boolean') return {ads_enabled:false};
    const output={};
    for(const k of names) {
        const v=fields[k];
        if(!v) continue;
        if(flags.includes(k)) {
            if(typeof v.booleanValue!=='boolean') return {ads_enabled:false};
            output[k]=v.booleanValue;
        } else {
            if(!/^[0-9]{1,10}$/.test(v.integerValue)||Number(v.integerValue)>2147483647) return {ads_enabled:false};
            output[k]=Number(v.integerValue);
        }
    }
    return validateAds(output);
}
module.exports={validateAds,readAds};
