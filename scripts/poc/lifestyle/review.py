"""生成本机离线看图标注页，也可将已审核的文件合并到仓库标准答案。"""
from prepare import DATA, WORK, PROFILE, local_image, csv, json, dump
from urllib.parse import quote
import os
import hashlib,sys
from pathlib import Path

with (DATA/'manifest.csv').open(encoding='utf8') as f:
    paths={r['id']:quote(Path(os.path.relpath(local_image(r),WORK)).as_posix()) for r in csv.DictReader(f)}
    ids=list(paths)
questions=json.loads((DATA/'queries.json').read_bytes())
truth=json.loads((DATA/'ground_truth.json').read_bytes())
version=hashlib.sha256((DATA/'manifest.csv').read_bytes()+(DATA/'queries.json').read_bytes()).hexdigest()
if len(sys.argv)>1:
    changes=json.loads(Path(sys.argv[1]).read_bytes())
    if changes['version']!=version:
        raise ValueError('图库或题面版本不符')
    for key,chosen in changes['reviewed'].items():
        if not isinstance(chosen,list) or not set(chosen)<=set(ids):
            raise ValueError(key)
        truth[key].update(ids=sorted(set(chosen)),basis='human')
    if (DATA/'pairs.json').exists():
        for pair in json.loads((DATA/'pairs.json').read_bytes()):
            a,b,c=(set(truth[pair[k]]['ids']) for k in ('base','positive','negative'))
            if not b or not c or b & c or b | c != a:
                raise ValueError(f"请一起检查基础题和正反两题，未写入任何答案。{pair}")
    dump('ground_truth.json',truth)
    if (DATA/'version.json').exists():
        version_info=json.loads((DATA/'version.json').read_bytes())
        version_info['files']['ground_truth.json']=hashlib.sha256((DATA/'ground_truth.json').read_bytes()).hexdigest()
        version_info['reviewed']=[k for k,v in truth.items() if v['basis']=='human']
        dump('version.json',version_info)
else:
    html="""<!doctype html><meta charset=utf-8><title>DropZone 评测核对</title>
<style>body{background:#f5f6fa;font:16px system-ui;margin:0;color:#18283d}header{position:sticky;top:0;background:white;padding:16px;box-shadow:0 2px 6px #1232}button,select{padding:9px;margin:3px;font:inherit}main{display:grid;grid-template-columns:repeat(auto-fill,minmax(185px,1fr));gap:9px;padding:16px}article{text-align:center;cursor:pointer;border:4px solid transparent;background:white}article.on{border-color:#157857;background:#dcf6ed}img{width:100%;height:155px;object-fit:contain}</style>
<header><b>核对相关图片</b> <select id="q"></select><button id="ok">确认本题</button><button id="save">导出已确认题</button><div id="msg"></div>
点击图片切换选择，点击编号看大图。绿色为预选。确认空集前请看完整图库。关闭前请导出。</header><main></main>
<script>
const [ids,qs,gt,version,paths]=DATA, reviewed={}, drafts={}, grid=document.querySelector('main');
const q=document.querySelector('#q'),ok=document.querySelector('#ok'),save=document.querySelector('#save'),msg=document.querySelector('#msg');
const storageKey='dz-review-'+version;
try{const old=JSON.parse(localStorage.getItem(storageKey));if(old&&confirm('继续上次核对进度？')){
 Object.assign(reviewed,old.reviewed);Object.assign(drafts,old.drafts)
}}catch{}
function remember(){try{localStorage.setItem(storageKey,JSON.stringify({reviewed,drafts}))}catch{}}
let chosen;
function statusLine(){msg.textContent='已选 '+chosen.size+' 张 · 已确认 '+Object.keys(reviewed).length+' 题 · '+(reviewed[q.value]?'本题已确认':'本题待确认')}
function priority(row){return ['screenshot','multi_screen'].includes(row.group)?2:Number(gt[row.id].basis==='pending')}
for(const row of [...qs].sort((a,b)=>priority(b)-priority(a))){
 q.add(new Option(row.id+' '+row.text+(row.parent?'（接 '+row.parent+'）':''),row.id))
}
function show(){
 const key=q.value;chosen=new Set(drafts[key]||reviewed[key]||gt[key].ids);grid.replaceChildren();
 for(const id of [...ids].sort((a,b)=>chosen.has(b)-chosen.has(a)||b.startsWith('R')-a.startsWith('R'))){
 const url=paths[id];
 const el=document.createElement('article');el.classList.toggle('on',chosen.has(id));
 el.innerHTML='<img loading="lazy" src="'+url+'"><a target="_blank" href="'+url+'">'+id+'</a>';
 el.firstChild.onclick=()=>{if(chosen.has(id))chosen.delete(id);else chosen.add(id);delete reviewed[key];drafts[key]=[...chosen];remember();el.classList.toggle('on');statusLine()};
 grid.append(el)}
 statusLine();scrollTo(0,0)
}
q.onchange=show;ok.onclick=()=>{if(chosen.size||confirm('已检查全部图片，确实没有正确答案？')){reviewed[q.value]=[...chosen];remember();statusLine()}};
save.onclick=()=>{const a=document.createElement('a');a.href=URL.createObjectURL(new Blob([JSON.stringify({version,reviewed})]));a.download='reviewed.json';a.click()};show()
</script>"""
    WORK.mkdir(parents=True,exist_ok=True)
    page=html.replace('=DATA,','='+json.dumps([ids,questions,truth,version,paths]).replace('</','<\\/')+',')
    name='review.html' if PROFILE=='v1' else 'review-'+PROFILE+'.html'
    (WORK/name).write_text(page,encoding='utf8')
