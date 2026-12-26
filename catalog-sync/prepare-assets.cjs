'use strict';
const fs=require('node:fs');
const path=require('node:path');
const {spawnSync}=require('node:child_process');
const {readPrevious}=require('./export.cjs');
const {sha}=require('./public.cjs');
function check(value,message) {if(!value)throw Error(message);}
function verified(state,source) {
    const r=spawnSync(process.execPath,[path.join(__dirname,'sign.cjs'),'--state',state,'--dir',source,'--verify-only'],
        {windowsHide:true,stdio:'ignore',timeout:30000});
    return !r.error && r.status===0;
}
function stageBackup(state,origin,verify=verified) {
    check(path.isAbsolute(state),'Use an absolute state path');
    const file=path.join(state,'publish','last-good.json');
    check(fs.existsSync(file),'No confirmed Pages deployment. No bundled data added.');
    const good=JSON.parse(fs.readFileSync(file,'utf8'));
    check(/^film-tube-[a-f0-9]{14}$/.test(good.project) &&
        origin==='https://'+good.project+'.pages.dev/catalog/v1/', 'Wrong catalog project');
    check(/^[a-f0-9-]{36}$/.test(good.run) && /^[a-f0-9]{64}$/.test(good.digest),'No local version for this live deployment');
    const root=path.join(state,'publish','runs',good.run);
    const src=path.join(root,'catalog','v1');
    check(verify(state,root),'Invalid signature');
    const bytes=fs.readFileSync(path.join(src,'manifest.json'));
    check(sha(bytes)===good.digest,'Incorrect digest');
    const catalog=readPrevious(root);
    check(catalog.version===good.version && catalog.movies.length===good.movieCount && good.movieCount>=100,'Incomplete catalog');
    check(!catalog.movies.some(row=>/^archive-|^local-fixture-/.test(row.vid)),'Do not bundle archive data');
    const dir=path.join(state,'live-assets',good.digest);
    const list=['manifest.json',good.digest+'.sig',...JSON.parse(bytes).shards.map(s=>s.file)];
    if(!fs.existsSync(dir)) {
        const parent=path.dirname(dir);
        fs.mkdirSync(parent,{recursive:true});
        const temp=fs.mkdtempSync(path.join(parent,'stage-'));
        const dest=path.join(temp,'catalog','v1');
        fs.mkdirSync(dest,{recursive:true});
        for(const name of list)fs.copyFileSync(path.join(src,name),path.join(dest,name),fs.constants.COPYFILE_EXCL);
        fs.renameSync(temp,dir);
    }
    const dest=path.join(dir,'catalog','v1');
    check(fs.readdirSync(dir).join()==='catalog' && fs.readdirSync(path.join(dir,'catalog')).join()==='v1'
        && fs.readdirSync(dest).length===list.length && list.every(n=>fs.readFileSync(path.join(dest,n)).equals(fs.readFileSync(path.join(src,n)))),'Staged assets changed');
    return dir;
}
module.exports={stageBackup};
if(require.main===module) {
    try {
        const state=process.argv[2];
        const java=fs.readFileSync(path.join(__dirname,'../Restored_Kino/app/src/main/java/com/film/tube/CatalogTrust.java'),'utf8');
        const key=fs.readFileSync(path.join(state,'public-key.txt'),'utf8').trim();
        check(java.includes('KEY = "'+key+'"'),'App and signing keys differ');
        console.log(stageBackup(state,java.match(/BASE = "([^"]+)"/)[1]));
    } catch(e) {console.error(e.code?'Could not read verified public snapshot':e.message);process.exitCode=1;}
}
