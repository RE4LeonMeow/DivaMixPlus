'use strict';
if(!Element.prototype.replaceChildren)Element.prototype.replaceChildren=function(...items){this.textContent='';this.append(...items);};

const names = {
    a:'A', b:'B', x:'X', y:'Y', l:'L', r:'R', zl:'ZL', zr:'ZR',
    minus:'−', plus:'+', ls:'L3', rs:'R3', stick_l:'Left stick',
    stick_r:'Right stick', dpad:'D-pad', menu:'Pause'
};
const fallback = {
    a:[.89,.60,.075,.16], b:[.82,.75,.075,.16], x:[.82,.45,.075,.16], y:[.75,.60,.075,.16],
    l:[.26,.21,.13,.14], r:[.78,.21,.13,.14], zl:[.12,.21,.12,.14], zr:[.91,.21,.12,.14],
    minus:[.42,.085,.035,.075], plus:[.62,.085,.035,.075], ls:[.36,.41,.05,.11], rs:[.68,.41,.05,.11],
    stick_l:[.21,.58,.20,.44], stick_r:[.62,.75,.17,.38], dpad:[.41,.76,.18,.40], menu:[.52,.055,.065,.065]
};
const byId = id => document.getElementById(id);
const pad = byId('pad');
const selector = byId('which');
const data = JSON.parse(Editor.load(Math.round(innerWidth*devicePixelRatio), Math.round(innerHeight*devicePixelRatio)));
const buttons = {};
const held = new Map();
const fields = [];
let selected = 'a';
let testing = false;
let drag = null;

function box(id) {
    return data.edits[id] || data.defaults[id] || [...fallback[id], 1];
}

function opacity(id, alpha) {
    const master = data.opacity / 100;
    return alpha * (id === 'menu' ? Math.max(.5, master) : master);
}

function setBox(values) {
    for (let axis = 0; axis < 2; axis++) {
        const half = values[axis + 2] / 2;
        values[axis] = Math.min(1 - half, Math.max(half, values[axis]));
    }
    data.edits[selected] = values;
    draw();
}

function draw() {
    for (const [id, button] of Object.entries(buttons)) {
        const [x,y,w,h,alpha] = box(id);
        const size = Math.min(pad.clientWidth*w, pad.clientHeight*h);
        const label = id === 'menu' ? '☰' : names[id];
        const maxSize = id.startsWith('stick') || id === 'dpad' ? size * .2 : size * .5;
        const font = Math.max(6, Math.min(23, maxSize, pad.clientWidth*w/(id.startsWith('stick') ? 1 : label.length)*1.35));
        Object.assign(button.style, {
            left:(x-w/2)*100+'%', top:(y-h/2)*100+'%', width:100*w+'%', height:100*h+'%',
            opacity:testing ? opacity(id, alpha) : Math.max(id === selected ? .85 : .30, opacity(id,alpha)),
            fontSize:font+'px'
        });
        button.classList.toggle('chosen', !testing && selected === id);
    }
    selector.value = selected;
    const effective = Math.round(100 * opacity(selected, box(selected)[4]));
    byId('status').textContent = 'Drag to move. In-game opacity ' + effective + '%.';
    fields.forEach(({slider,output},index) => {
        slider.value = Math.round(box(selected)[index+2]*100);
        output.textContent = slider.value+'%';
    });
}

function updateDirection(id, event, origin) {
    const button = buttons[id];
    const rect = button.getBoundingClientRect();
    const stick = id.startsWith('stick');
    const x = 2*(event.clientX - (stick ? origin.x : rect.left+rect.width/2))/rect.width;
    const y = 2*(event.clientY - (stick ? origin.y : rect.top+rect.height/2))/rect.height;
    const length = Math.hypot(x,y);
    if (stick) {
        const knob = button.firstChild;
        let strength = Math.min(1,Math.max(0,(length-.05)/.95));
        if (id === 'stick_r') strength *= .7+.3*strength;
        const travel = length ? (id==='stick_r'?24:21)*strength/length : 0;
        knob.style.left = (50+travel*x)+'%';
        knob.style.top = (50+travel*y)+'%';
    } else if (id === 'dpad') {
        const directions = [-y,y,-x,x];
        Array.from(button.children).forEach((arrow,i) => {
            arrow.classList.toggle('active', length>.25 && directions[i]>length*Math.sin(Math.PI/8));
        });
    }
}

function release(pointer) {
    const current = held.get(pointer);
    held.delete(pointer);
    if (drag && drag.pointer === pointer) drag = null;
    if (!current || [...held.values()].some(touch => touch.id === current.id)) return;
    const button = buttons[current.id];
    button.classList.remove('held');
    for (const part of button.children) {
        part.classList.remove('active');
        if (part.classList.contains('knob')) part.style.cssText = '';
    }
}

// Use the runtime atlas, including its transparent margins and pressed states.
const device=innerWidth/innerHeight>=1.9?'phone':'tablet';
const rows=layout=>Editor.theme(layout).trim().split('\n').map(line=>line.split('\t'));
const atlas=rows(false);
const design=atlas.find(r=>r[0]==='layout' && r[1]===device);
const sizes=rows(true).filter(r=>r[0]===device);
const sheet=new Image();
function skinControl(id,button){
    const bounds=sizes.find(r=>r[1]===id);
    if(!bounds || !design || !sheet.naturalWidth)return;
    const w=Number(bounds[6])*Number(design[3]),h=Number(bounds[7])*Number(design[3]);
    const scale=Number(design[5]);
    const directions=['up','down','left','right'];
    const frames=atlas.filter(r=>r[0]==='sprite' && r[1]===device && r[2]===id);
    if(!frames.length)return;
    button.classList.add('themed');
    if(!button.children.length)button.textContent='';
    for(const [, , ,part,state,x,y,sw,sh,dx,dy] of frames){
        const knob=state==='knob';
        const target=knob?button.firstChild:id==='dpad'?button.children[directions.indexOf(part)]:button;
        if(!target)continue;
        if(target!==button && !target.childElementCount)target.textContent='';
        const sprite=document.createElement('i');
        sprite.className='sprite '+(knob?'cap':state);
        const tw=sw/scale,th=sh/scale;
        Object.assign(sprite.style,{
            width:100*tw/w+'%',height:100*th/h+'%',
            left:50+100*Number(dx)/w+'%',top:50+100*Number(dy)/h+'%',
            backgroundImage:'url("overlay/'+device+'.png")',
            backgroundSize:(100*sheet.naturalWidth/sw)+'% '+(100*sheet.naturalHeight/sh)+'%',
            backgroundPosition:(100*x/(sheet.naturalWidth-sw))+'% '+(100*y/(sheet.naturalHeight-sh))+'%'
        });
        target.append(sprite);
    }
}
sheet.onload=()=>{for(const [id,button] of Object.entries(buttons))skinControl(id,button);};
sheet.src='overlay/'+device+'.png';

function makeControl(id,label) {
    const button = document.createElement('button');
    button.className = 'control';
    button.setAttribute('aria-label',label);
    if (id.startsWith('stick')) {
        button.classList.add('stick');
        const knob = document.createElement('span');
        knob.className = 'knob';
        knob.textContent = id === 'stick_l' ? 'L' : 'R';
        button.append(knob);
    } else if (id === 'dpad') {
        button.classList.add('dpad');
        for (const arrow of ['▲','▼','◀','▶']) {
            const direction = document.createElement('span');
            direction.textContent = arrow;
            button.append(direction);
        }
    } else {
        button.textContent = id === 'menu' ? '☰' : label;
        if (['a','b','x','y','plus','minus','ls','rs'].includes(id)) button.classList.add('round');
    }
    selector.add(new Option(label,id));
    pad.append(button);
    buttons[id] = button;
    button.onpointerdown = event => {
        event.preventDefault();
        button.setPointerCapture(event.pointerId);
        if (testing) {
            const origin = {id,x:event.clientX,y:event.clientY};
            held.set(event.pointerId,origin);
            button.classList.add('held');
            updateDirection(id,event,origin);
        } else if (!drag) {
            selected = id;
            drag = {pointer:event.pointerId,x:event.clientX,y:event.clientY,initial:[...box(id)]};
            draw();
        }
    };
    button.onpointermove = event => {
        if (testing) {
            const origin = held.get(event.pointerId);
            if (origin) updateDirection(id,event,origin);
            return;
        }
        if (!drag || drag.pointer !== event.pointerId) return;
        const next = [...drag.initial];
        next[0] += (event.clientX-drag.x)/pad.clientWidth;
        next[1] += (event.clientY-drag.y)/pad.clientHeight;
        setBox(next);
    };
    button.onlostpointercapture = event => release(event.pointerId);
}

function makeSetting(label,index) {
    const row = document.createElement('div');
    row.className = 'setting';
    const title = document.createElement('label');
    const slider = document.createElement('input');
    const output = document.createElement('output');
    const track = document.createElement('div');
    title.textContent = label;
    title.htmlFor = slider.id = label.toLowerCase();
    track.className = 'track';
    slider.type = 'range';
    slider.min = index === 4 ? 0 : 1;
    slider.max = 100;
    slider.oninput = () => {
        const values = [...box(selected)];
        values[index] = Number(slider.value)/100;
        setBox(values);
    };
    function step(delta) {
        const button = document.createElement('button');
        button.textContent = delta < 0 ? '−' : '+';
        button.setAttribute('aria-label',(delta<0?'Decrease ':'Increase ')+label.toLowerCase());
        button.onclick = () => {
            slider.value = Number(slider.value)+delta;
            slider.oninput();
        };
        return button;
    }
    track.append(step(-1),slider,step(1));
    row.append(title,output,track);
    byId('sliders').append(row);
    fields.push({slider,output});
}

function fit() {
    const workspace = byId('workspace');
    const aspect = innerWidth/innerHeight;
    const width = Math.min(workspace.clientWidth-8,(workspace.clientHeight-8)*aspect);
    pad.style.width = width+'px';
    pad.style.height = width/aspect+'px';
    draw();
}

function profileResult(values,message){
    if(values){
        data.edits=values;
        draw();
    }
    byId('status').textContent=message;
}
byId('shareControls').onclick=()=>Editor.profile(JSON.stringify(data.edits));
byId('loadControls').onclick=()=>Editor.profile(null);

function testMode(active) {
    for (const pointer of held.keys()) release(pointer);
    drag = null;
    testing = active;
    document.body.classList.toggle('testing',active);
    byId('exitTest').hidden = !active;
    fit();
}

for (const [id,label] of Object.entries(names)) makeControl(id,label);
['Width','Height','Opacity'].forEach((label,i) => makeSetting(label,i+2));
selector.onchange = () => { selected = selector.value; draw(); };
byId('reset').onclick = () => { delete data.edits[selected]; draw(); };
byId('close').onclick = byId('cancel').onclick = () => Editor.close();
byId('save').onclick = () => {
    if (!Editor.save(JSON.stringify(data.edits))) byId('status').textContent = 'Could not save this layout.';
};
byId('test').onclick = () => testMode(true);
byId('exitTest').onclick = () => testMode(false);
addEventListener('resize',fit);
fit();

document.addEventListener('contextmenu',e=>{
    if(e.target.closest('button,summary,[role="button"],label,img') && !e.target.closest('input,textarea'))e.preventDefault();
});
