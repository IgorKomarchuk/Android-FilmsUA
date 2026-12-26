'use strict';

const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const {spawnSync} = require('node:child_process');
const {parseArgs} = require('node:util');
const {build, readPrevious} = require('./export.cjs');
const {sha} = require('./public.cjs');

function check(condition,reason) {
    if (!condition) throw new Error(reason);
}

function folder(dir) {
    const normalized=path.resolve(dir);
    for (let p=normalized; ; p=path.dirname(p)) {
        const stat=fs.lstatSync(p);
        check(stat.isDirectory() && !stat.isSymbolicLink(),'Unsafe directory');
        if (path.dirname(p)===p) break;
    }
    return fs.realpathSync.native(normalized);
}

function singleFile(file,max) {
    const st=fs.lstatSync(file);
    check(st.isFile() && !st.isSymbolicLink() && st.nlink===1 && st.size<=max,'Unsafe file');
    return fs.readFileSync(file);
}

function inside(parent,child) {
    const rel=path.relative(parent,child);
    return rel!== '..' && !rel.startsWith('..'+path.sep) && !path.isAbsolute(rel);
}

function headers(files) {
    const lines=[
        '/*',
        '  X-Content-Type-Options: nosniff',
        '/catalog/v1/manifest.json',
        '  Cache-Control: public, no-cache, must-revalidate'
    ];
    for (const file of files) {
        lines.push('/catalog/v1/'+file,'  Cache-Control: public, max-age=31536000, immutable');
    }
    return Buffer.from(lines.join('\n')+'\n');
}

function validateRoot(stateDir,exportDir) {
    check(path.isAbsolute(stateDir),'Use an absolute path for --state');
    const state=folder(stateDir);
    const root=folder(exportDir);
    check(!inside(root,state) && !inside(path.join(state,'private'),root),'Unsafe state/output overlap');
    const catalog=folder(path.join(root,'catalog'));
    const v1=folder(path.join(catalog,'v1'));
    const top=fs.readdirSync(root);
    check(top.every(name=>name==='catalog'||name==='_headers') &&
        fs.readdirSync(catalog).join() === 'v1','Unexpected entries in public directory');
    const bytes=singleFile(path.join(v1,'manifest.json'),256*1024);
    const signatureName=sha(bytes)+'.sig';
    const publicFiles=fs.readdirSync(v1);
    for (const name of publicFiles) {
        check(name===signatureName||name==='manifest.json'||/^[a-f0-9]{64}\.json$/.test(name),'Unknown public file');
        const stat=fs.lstatSync(path.join(v1,name));
        check(stat.isFile() && stat.nlink===1,'Linked or non-regular file');
    }

    // Validate every digest, then regenerate the public projection to reject injected metadata
    // even if its author recalculated all of the hashes.
    const data=readPrevious(root);
    const manifest=JSON.parse(bytes);
    check(Number.isSafeInteger(manifest.generatedAt) && manifest.generatedAt>0,'Invalid generation timestamp');
    const rebuilt=build(data,{now:manifest.generatedAt,ads:manifest.ads});
    // Accept harmless JSON formatting changes without ever re-serializing the signed payload.
    const compact=bytes.toString('utf8').replace(/"(?:[^"\\]|\\.)*"|[\t\r\n ]+/g,token=>token[0]==='"'?token:'');
    check(compact===JSON.stringify(rebuilt.manifest),'Export is not a strict public projection');
    const files=[...rebuilt.files.keys(),signatureName];
    const expected=new Set(['manifest.json',...files]);
    check(publicFiles.every(name=>expected.has(name)),'Unreferenced file in public directory');
    const headerFile=path.join(root,'_headers');
    const policies=headers(files);
    if (top.includes('_headers')) {
        check(singleFile(headerFile,8192).equals(policies),'Unexpected Pages headers');
    }
    return {state,root,bytes,policies,headerFile,signatureFile:path.join(v1,signatureName),
        hasHeaders:top.includes('_headers'),hasSignature:publicFiles.includes(signatureName)};
}

function identity(state) {
    const encoded=singleFile(path.join(state,'public-key.txt'),4096).toString('utf8').trim();
    const spki=Buffer.from(encoded,'base64');
    const key=crypto.createPublicKey({key:spki,format:'der',type:'spki'});
    check(key.asymmetricKeyType==='rsa' && key.asymmetricKeyDetails.modulusLength>=2048 &&
        key.export({format:'der',type:'spki'}).equals(spki) && spki.toString('base64')===encoded,
        'Invalid catalog public key');
    const fingerprint=sha(spki);
    const project=singleFile(path.join(state,'project-name.txt'),128).toString('utf8').trim();
    check(project==='film-tube-'+fingerprint.slice(0,14),'Project/key binding mismatch');
    return {key,fingerprint,project};
}

// Only the path and public fingerprint cross the process boundary. PowerShell reads the exact
// validated manifest on stdin and returns the binary signature, with no private bytes in Node.
const ps = String.raw`
$ErrorActionPreference='Stop'
$rsa=[Security.Cryptography.RSA]::Create()
$plain=$null
try {
    $protected=[IO.File]::ReadAllBytes($env:FILM_CATALOG_KEYFILE)
    $plain=[Security.Cryptography.ProtectedData]::Unprotect(
        $protected,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)
    $consumed=0
    $rsa.ImportPkcs8PrivateKey($plain,[ref]$consumed)
    $hash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($rsa.ExportSubjectPublicKeyInfo()))
    if ($consumed -ne $plain.Length -or $hash -ne $env:FILM_CATALOG_SPKI_SHA) { throw 'Key mismatch' }
    $signature=$rsa.SignData([Console]::OpenStandardInput(),[Security.Cryptography.HashAlgorithmName]::SHA256,
                             [Security.Cryptography.RSASignaturePadding]::Pkcs1)
    [Console]::OpenStandardOutput().Write($signature,0,$signature.Length)
} finally {
    if ($null -ne $plain) { [Array]::Clear($plain,0,$plain.Length) }
    $rsa.Dispose()
}
`;

function signRaw(snapshot,fingerprint) {
    check(process.platform==='win32','Signing requires PowerShell 7 and Windows DPAPI');
    const keyFile=path.join(folder(path.join(snapshot.state,'private')),'catalog-v1.dpapi');
    const st=fs.lstatSync(keyFile);
    check(st.isFile() && st.nlink===1 && st.size>0 && st.size<=16384,'Unexpected protected key file');
    const result=spawnSync('pwsh.exe',['-NoLogo','-NoProfile','-NonInteractive','-Command',ps],{
        windowsHide:true, input:snapshot.bytes, maxBuffer:16384, timeout:180000,
        env:{...process.env,FILM_CATALOG_KEYFILE:keyFile,FILM_CATALOG_SPKI_SHA:fingerprint}
    });
    check(result.status===0 && !result.error,'Could not sign with this Windows identity');
    return result.stdout;
}

function run(state,dir,verifyOnly=false) {
    const original=validateRoot(state,dir);
    const {key,project,fingerprint}=identity(original.state);
    check(!verifyOnly || (original.hasHeaders && original.hasSignature),'Unsigned release');
    const sig=original.hasSignature ? singleFile(original.signatureFile,1024) : signRaw(original,fingerprint);
    check(crypto.verify('sha256',original.bytes,{key,padding:crypto.constants.RSA_PKCS1_PADDING},sig),
        'Signature verification failed');
    if (!verifyOnly) {
        // A staged export is private to the publisher. Check it again after the child process.
        const fresh=validateRoot(state,dir);
        check(fresh.root===original.root && fresh.bytes.equals(original.bytes),'Export changed during signing');
        if (!original.hasSignature) fs.writeFileSync(original.signatureFile,sig,{flag:'wx'});
        if (!original.hasHeaders) fs.writeFileSync(original.headerFile,original.policies,{flag:'wx'});
        return run(state,dir,true);
    }
    return {project,manifest:sha(original.bytes),verified:true};
}

module.exports={validateRoot,run};
if (require.main===module) {
    try {
        const {values:args}=parseArgs({options:{
            state:{type:'string'},dir:{type:'string'},'verify-only':{type:'boolean'}
        }});
        check(args.state && args.dir,'Missing --state or --dir');
        console.log(JSON.stringify(run(args.state,args.dir,args['verify-only'])));
    } catch {
        // Do not print untrusted catalog fields, credentials, key data or PowerShell errors.
        console.error('Catalog verification failed. Check the public export, signing identity and file permissions.');
        process.exitCode=1;
    }
}
