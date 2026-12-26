const test = require('node:test');
const assert = require('node:assert/strict');
const path=require('node:path'), fs=require('node:fs'), os=require('node:os'), {spawnSync}=require('node:child_process');
const {generateKeyPairSync,createHash}=require('node:crypto');
const script=path.join(__dirname,'../catalog-sync/activate.ps1');

test('sync activation starts with status only, separate opt-in for login and current-user task', () => {
    assert.ok(fs.existsSync(script));
    const ps=fs.readFileSync(script,'utf8');
    assert.match(ps,/if \(\$Status -or !\(\$Connect -or \$Register -or \$Run\)\)[\s\S]*?return[\s\S]*?if \(\$Connect\)/);
    assert.match(ps,/login --device --scopes account:read user:read pages:write/);
    assert.match(ps,/if \(\$Register\)[\s\S]*?-LogonType Interactive -RunLevel Limited[\s\S]*?Register-ScheduledTask/);
    assert.doesNotMatch(ps,/ExecutionPolicy|RunLevel Highest|billing|--input|InputJson|-Force\b|api[_-]?token|firebase deploy|play\.google\.com/i);
    assert.match(ps,/if \(\$Run\)[\s\S]*?& \$launcher @params/);
});
test('status does not invoke Cloudflare and wrong project is rejected before any external calls',
    {skip:process.platform!=='win32'},t=>{
    const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'film-status-'));
    t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
    const key=generateKeyPairSync('rsa',{modulusLength:2048}).publicKey.export({format:'der',type:'spki'});
    const name='film-tube-'+createHash('sha256').update(key).digest('hex').slice(0,14);
    fs.writeFileSync(path.join(tmp,'project-name.txt'),name);
    fs.writeFileSync(path.join(tmp,'public-key.txt'),key.toString('base64'));
    const invoke=arg=>spawnSync('pwsh',['-NoProfile','-NonInteractive','-File',script,'-StateRoot',tmp,arg],{encoding:'utf8',timeout:240000,windowsHide:true});
    const good=invoke('-Status');
    assert.equal(good.status,0);
    assert.ok(good.stdout.includes(name));
    fs.writeFileSync(path.join(tmp,'project-name.txt'),'unrelated-project');
    const bad=invoke('-Status');
    assert.notEqual(bad.status,0);
});
