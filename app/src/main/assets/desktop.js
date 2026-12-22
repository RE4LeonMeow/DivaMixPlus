'use strict';
if(!Element.prototype.replaceChildren)Element.prototype.replaceChildren=function(...items){this.textContent='';this.append(...items);};
const byId = id => document.getElementById(id);
const slotNames = ['Base game', 'Update 1.0.6', 'DLC (optional)'];
let page = 'home';
let records = [];
let inspecting = false;
let destination = null;
let returnFocus = null;

function show(next) {
    document.querySelectorAll('details[open]').forEach(menu => menu.open = false);
    page = ['settings','rom','display','logs','socials','credits'].includes(next) ? next : 'home';
    byId('stage').inert = page !== 'home';
    byId('panel').hidden = page === 'home';
    byId('grid').hidden = page !== 'settings';
    byId('rom').hidden = page !== 'rom';
    byId('display').hidden = page !== 'display';
    byId('credits').hidden=page!=='credits';
    byId('socials').hidden=page!=='socials';
    byId('logs').hidden = page !== 'logs';
    if (page === 'logs') byId('report').textContent = Diva.report();
    byId('up').disabled = page === 'settings';
    byId('path').textContent = {credits:'› Credits',socials:'› Socials',rom:'› ROM',display:'› Display',logs:'› Logs'}[page] || '';
    byId('paper').scrollTop = 0;
    refreshStatus();
    Diva.page(page);
}

function refreshStatus() {
    byId('status').textContent = {
        settings:byId('grid').querySelectorAll('button:not([hidden])').length+' items',
        credits:'Thank you for helping make DivaMix+ possible!',
        socials:'Links open in your browser or the matching app.',
        logs:'Save a copy to share with your playtest report.',
        rom: inspecting ? 'Checking selected packages…' : records.length + (records.length === 1 ? ' package selected' : ' packages selected'),
        display:'Preferred render height for gameplay.'
    }[page] || '';
}

function node(tag, className, value) {
    const element = document.createElement(tag);
    if (className) element.className = className;
    if (value) element.textContent = value;
    return element;
}

function sync(rows, resolution, busy, installed, pending=0) {
    records = rows;
    inspecting = busy;
    byId('start').disabled = busy;
    byId('start').textContent = busy ? 'Checking…' : 'Start';
    const container = byId('rom');
    container.replaceChildren();
    if(installed) container.append(node('p','installedNote','Base game installed. DLC is optional. Start skips pending DLC. Deselect to disable installed packs on next Start.'));
    slotNames.forEach((name, i) => {
        const slot = i + 1;
        const section = node('section','slot');
        const row = node('div','row');
        const choose = node('button','bevel',slot === 3 ? 'Add files…' : 'Choose…');
        choose.disabled = busy;
        choose.setAttribute('aria-label','Choose ' + name);
        choose.onclick = () => Diva.choose(slot);
        row.append(node('b','',name),choose);
        section.append(row);
        for (const [id, fileName] of rows.filter(([id]) => id.startsWith(slot + '/'))) {
            const entry = node('div','entry');
            const remove = node('button','','Deselect');
            remove.disabled = busy;
            remove.setAttribute('aria-label','Remove ' + fileName);
            remove.onclick = () => Diva.remove(id);
            entry.append(node('span','',fileName),remove);
            section.append(entry);
        }
        if(slot===3 && rows.some(([id])=>id.startsWith('3/'))){
            if(!installed)section.append(node('p','','Install the base game first. Return here for optional DLC.'));
            else if(pending>0){
                const install=node('button','bevel','Install selected DLC ('+pending+' new)…');
                install.disabled=busy;
                install.onclick=()=>requestImportKeys(true);
                section.append(install);
            }else section.append(node('p','',pending===0?'Selected DLC ready.':'Cannot read installed DLC.'));
        }
        container.append(section);
    });
    if (Diva.runtimeInstalled()) {
        const storage=Diva.gameStorage();
        const card=storage===2||storage===3;
        const storageButton=node('button','bevel',card?'Use internal storage…':'Use SD card…');
        storageButton.disabled=busy||storage===0||storage===3;
        storageButton.onclick=()=>notice('Game storage',installed?
          'Copy and verify the installed game and DLC, then remove the old app-managed copy? Keep both volumes connected. Saves, mods and shader cache stay on the phone.':
          'Install game data on '+(card?'internal storage':'the SD card')+'? Saves and mods stay on the phone.',card?'storagePhone':'storageCard',true);
        container.append(node('p','installedNote',['Internal storage · No writable SD card detected','Internal storage','SD card · Keep it inserted to play','Reconnect the original SD card'][storage]),storageButton);
        const importButton=node('button','bevel','Advanced: import prepared folder…');
        importButton.disabled=busy;
        importButton.onclick=()=>Diva.choosePreparedFolder();
        container.append(importButton);
    }
    byId('resolutions').value=String(resolution);
    const [mode,aspect,skip,aa,bookFold]=JSON.parse(Diva.displayOptions());
    byId('screens').options[2].disabled=!!bookFold;
    byId('screens').selectedIndex=mode;byId('aspect').selectedIndex=aspect;
    byId('skipIntro').checked=skip;byId('oversample').checked=aa;
    displayHelp();
    refreshStatus();
}

function importProgress(done,total) {
    byId('status').textContent='Importing game data… '+(done/1073741824).toFixed(1)+' GiB copied';
}
function notice(title, text, next = null, info = false) {
    destination = next;
    byId('cancelNotice').hidden=!['clearShaders','keys','storageCard','storagePhone'].includes(next);
    byId('aboutBody').hidden=true;
    byId('reason').parentElement.hidden=false;
    returnFocus = document.activeElement;
    byId('alertTitle').textContent = title;
    byId('reason').textContent = text;
    byId('messageIcon').src = 'icons/' + (info ? 'msg_information' : 'msg_error') + '.png';
    byId('modal').hidden = false;
    byId('panel').inert = true;
    byId('stage').inert = true;
    byId('ok').textContent=next==='keys'?'Select prod.keys…':'OK';
    byId('ok').focus();
}

function dismiss(accept) {
    byId('modal').hidden = true;
    byId('panel').inert = false;
    const next = accept && destination;
    destination = null;
    if(next==='storageCard'||next==='storagePhone'){show('rom');Diva.moveStorage(next==='storageCard');return;}
    if (next === 'clearShaders') { show('display'); Diva.clearShaders(); return; }
    if (next === 'keys') {
        show(page);
        Diva.importKeys();
        return;
    }
    show(next || page);
    if (next) {const target=byId('rom').querySelector('button');if(target)target.focus();}
    else if (returnFocus && returnFocus.isConnected) returnFocus.focus();
}

function missing() {
    notice('DivaMix+', 'No game ROM selected.\n\nGo to Settings > ROM to select your base game.', 'rom');
}

let skipScene=null;
function intro(finish) {
    const frame=byId('intro'), image=byId('introImage');
    const slides=[['logoname.png',2400],['caution.png',6200]];
    let timer, counter=0;
    byId('stage').inert=true;
    function next(){
        clearTimeout(timer);
        const item=slides[counter++];
        image.onload=image.onerror=null;
        if(!item){
            skipScene=null;frame.hidden=true;
            frame.onclick=frame.onkeydown=null;
            finish();return;
        }
        const id=counter;
        image.className='';
        image.dataset.slide=id===1?'logo':'caution';
        image.onload=()=>{
            if(id!==counter)return;
            clearTimeout(timer);
            image.className='shown';
            timer=setTimeout(()=>{
                image.className='leaving';
                timer=setTimeout(next,850);
            },item[1]);
        };
        timer=setTimeout(next,8000);
        image.onerror=next;
        image.src=item[0];
    }
    skipScene=frame.onclick=next;
    frame.onkeydown=e=>{if(!e.repeat && ['Enter',' '].includes(e.key)){e.preventDefault();next();}};
    frame.focus();
    next();
}
function init(initialPage, first, returning) {
    byId('plugins').hidden = !Diva.runtimeInstalled();
    byId('plugins').onclick=()=>Diva.pluginSettings(true);
    byId('profiles').hidden=!Diva.runtimeInstalled();
    byId('profiles').onclick=()=>Diva.profiles();
    byId('graphics').hidden=!Diva.runtimeInstalled();
    byId('graphics').onclick=()=>Diva.pluginSettings(false);
    byId('shaderSettings').hidden = !Diva.runtimeInstalled();
    const menu=byId('viewMenu');
    for(const entry of byId('grid').children){
        if(entry.hidden)continue;
        const link=node('button','',entry.textContent.trim());
        link.onclick=()=>{menu.parentElement.open=false;entry.click();};
        menu.append(link);
    }
    const ready=()=>{show(initialPage);if(first)missing();};
    if(returning || byId('skipIntro').checked){byId('intro').hidden=true;ready();}
    else intro(ready);
}

function goBack() {
    if(skipScene){skipScene();return true;}
    if (!byId('shaderWindow').hidden) return true;
    if (!byId('modal').hidden) dismiss(false);
    else if (page === 'settings') show('home');
    else if (page !== 'home') show('settings');
    else return false;
    return true;
}

byId('settings').onclick = () => show('settings');
byId('closePanel').onclick = byId('fileClose').onclick = () => show('home');
byId('about').onclick = () => {
    show(page);
    notice('About DivaMix+', '', null, true);
    byId('reason').parentElement.hidden=true;
    const [version,model,free,total]=JSON.parse(Diva.about());
    byId('version').textContent=version;
    byId('device').textContent=model;
    byId('memory').textContent=free+' / '+total+' MiB';
    byId('aboutBody').hidden=false;
};
document.addEventListener('click', event => {
    document.querySelectorAll('details[open]').forEach(menu => {
        if (!menu.contains(event.target)) menu.open = false;
    });
});
byId('up').onclick = () => show('settings');
byId('controls').onclick=()=>Diva.editControls();
byId('controller').onclick=()=>Diva.editController();
byId('saveLog').onclick = () => Diva.saveLog();
byId('closeNotice').onclick = () => dismiss(false);
byId('ok').onclick = () => dismiss(true);
document.querySelectorAll('[data-page]').forEach(button => button.onclick = () => show(button.dataset.page));
document.addEventListener('keydown', event => { if (event.key === 'Escape') goBack(); });
function missingForBoot(hasBase) {
    if (!hasBase) return missing();
    notice('Game startup', 'Select the US 1.0.6 update in Settings > ROM to prepare the game.', 'rom');
}
function requestImportKeys(addonsOnly=false) {
    if(addonsOnly){
        notice('Select prod.keys for DLC','Your DLC NSPs are already selected. Choose your own prod.keys file on this device. It stays local. Only new DLC will be installed.', 'keys',true);
        return;
    }
    notice('Prepare game', Diva.runtimeInstalled()
        ? 'Select your own prod.keys once to install the game from your NSP files. Allow 16 GB free. Install optional DLC separately under Settings → ROM.'
        : 'Choose your prod.keys to read the update. The key file is used only during import.', 'keys', true);
}
byId('cancelNotice').onclick=()=>dismiss(false);
['Ko-fi','GitHub','Discord','YouTube','Twitter / X','Twitch'].forEach((label,i)=>{
    const button=node('button','bevel');
    const icon=['ko-fi','github','discord','youtube','twitter','twitch'][i];
    if(icon){
        const img=node('img');img.src='icons/'+icon+'.png';img.alt='';
        if(i<3){
        const quick=node('button','bevel');
        quick.append(img.cloneNode());quick.setAttribute('aria-label',label);
        quick.onclick=()=>Diva.social(i);byId('quick').append(quick);
        }
        button.append(img);
    }
    button.append(document.createTextNode(label));button.onclick=()=>Diva.social(i);
    byId('socials').append(button);
});
// Keep short taps separate from a completed long press, including the
// delayed click sent by some Android WebViews when focus returns.
function holdAction(button,delay,screen,tap,hold){
    let timer,owner,consumed=false;
    function stop(){
        if(owner!=null)Diva.holding(false);
        clearTimeout(timer);
        owner=null;
    }
    function cancel(){if(owner!=null)consumed=true;stop();}
    button.onpointerdown=e=>{
        if(!e.isPrimary || e.button!==0 || owner!=null)return;
        consumed=false;owner=e.pointerId;
        button.setPointerCapture(owner);Diva.holding(true);
        timer=setTimeout(()=>{
            if(owner==null || button.disabled || document.hidden || page!==screen){cancel();return;}
            consumed=true;stop();hold();
        },delay);
    };
    button.onpointermove=e=>{
        const r=button.getBoundingClientRect();
        if(e.pointerId===owner && (e.clientX<r.left || e.clientX>r.right || e.clientY<r.top || e.clientY>r.bottom))cancel();
    };
    button.onpointerup=e=>{if(owner===e.pointerId)stop();};
    button.onpointercancel=button.onlostpointercapture=e=>{if(owner===e.pointerId)cancel();};
    window.addEventListener('blur',cancel);
    document.addEventListener('visibilitychange',cancel);
    button.onclick=e=>{if(!consumed || e.detail===0)tap();consumed=false;};
}
holdAction(byId('start'),39000,'home',()=>Diva.startPressed(),()=>Diva.holiday());
holdAction(byId('romEntry'),11000,'settings',()=>show('rom'),()=>Diva.wish());
byId('clearShaders').onclick = () => notice('Clear shader cache?', 'DivaMix+ will rebuild the shaders the next time you start the game.', 'clearShaders',true);
function shaderProgress(done,total) {
    byId('songActions').hidden=true;
    byId('shaderTitle').textContent='Shader cache';
    byId('setupLabel').textContent='Building first-time shader cache…';
    byId('stage').inert = byId('panel').inert = true;
    byId('shaderWindow').hidden = false;
    byId('shaderBar').max = total;
    byId('shaderBar').value = done;
    byId('shaderCount').textContent = done + ' of ' + total + ' shaders';
}
byId('cancelSongs').onclick=()=>Diva.cancelSongs();
byId('backgroundSongs').onclick=()=>Diva.backgroundSongs();
let denied=false;
function notificationUnavailable(){
    denied=true;
    byId('backgroundSongs').disabled=true;
    byId('backgroundSongs').textContent='Notifications off';
}
function songProgress(percent,index,total,background,cancelling){
    setupProgress(0,0);
    byId('songActions').hidden=index<1;
    byId('cancelSongs').disabled=cancelling;
    byId('backgroundSongs').disabled=cancelling||background||denied;
    byId('backgroundSongs').textContent=background?'Background enabled':denied?'Notifications off':'Run in background';
    byId('setupLabel').textContent=cancelling?'Cancelling conversion…':index>0?
        'Converting video '+index+' of '+total+' to H.264…':'Preparing songs and video…';
    if(percent>=0){
        byId('shaderBar').max=100;
        byId('shaderBar').value=percent;
    }
    byId('shaderCount').textContent=(percent>=0?percent+'% · ':'')+
        (background?'You can switch apps.':'Keep DivaMix+ open.');
}
function setupProgress(done,total) {
    byId('songActions').hidden=true;
    byId('stage').inert = byId('panel').inert = true;
    byId('shaderWindow').hidden = false;
    byId('shaderTitle').textContent='DivaMix+ Setup';
    byId('setupLabel').textContent=done?'Installing game files…':'Checking game and preparing modules…';
    const bar=byId('shaderBar');
    if(!done)bar.removeAttribute('value');
    else {bar.max=total;bar.value=done;}
    byId('shaderCount').textContent=total?(done/1e9).toFixed(2)+' of '+(total/1e9).toFixed(2)+' GB':'Please keep DivaMix+ open.';
}
function endShaderProgress() {
    denied=false;byId('songActions').hidden=true;
    byId('shaderWindow').hidden = true;
    byId('stage').inert = page !== 'home';
    byId('panel').inert = false;
}
for(const [height,label] of [[216,'0.3× · 384 × 216'],[288,'0.4× · 512 × 288'],[360,'0.5× · 640 × 360'],[432,'0.6× · 768 × 432'],[480,'0.667× · 854 × 480'],[486,'0.675× · 864 × 486'],[540,'0.75× · 960 × 540'],[576,'0.8× · 1024 × 576'],[648,'0.9× · 1152 × 648'],[720,'1× · 1280 × 720'],[1080,'1.5× (upscaled) · 1920 × 1080'],[1440,'2× (upscaled) · 2560 × 1440']]){
    byId('resolutions').add(new Option(label,height));
}
function displayHelp(){
    const locked=Number(byId('resolutions').value)!==720;
    byId('oversample').disabled=locked;
    if(locked)byId('oversample').checked=false;
    byId('screenHint').textContent=['','Use the unfolded inner screen. Game above, controls below. Galaxy Z Fold cover displays use a single layout.',
        'Open DivaMix+ on the controls screen. Android must expose a second presentation display. Otherwise the game stays here.'][byId('screens').selectedIndex];
    byId('aspectHint').textContent=['','','Can hide notes or HUD elements.','Fills any screen, including unusual ratios. Shapes may look wider.',
        'Requires a separate 21:9 camera mod. Changes presentation only.'][byId('aspect').selectedIndex];
}
function saveDisplay(){
    displayHelp();
    Diva.setDisplay(byId('screens').selectedIndex,byId('aspect').selectedIndex,byId('skipIntro').checked,byId('oversample').checked);
}
byId('resolutions').onchange=e=>{Diva.resolution(Number(e.target.value));saveDisplay();};
for(const name of ['screens','aspect','skipIntro','oversample'])byId(name).onchange=saveDisplay;


document.addEventListener('contextmenu',e=>{
    if(e.target.closest('button,summary,[role="button"],label,img') && !e.target.closest('input,textarea'))e.preventDefault();
});
