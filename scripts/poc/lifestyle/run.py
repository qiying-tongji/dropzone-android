"""固定输入集与题面，不给应用发送类别、来源路径或答案。按指定设备隔离运行。"""
import argparse, csv, hashlib, json, re, subprocess, uuid, zipfile
from prepare import DATA,WORK,PROFILE,local_image

PKG='com.bitocean.dropzone'


def pack(path,mode,small):
    with (DATA/'manifest.csv').open(encoding='utf8') as f:
        rows=list(csv.DictReader(f))
    questions=json.loads((DATA/'queries.json').read_text(encoding='utf8'))
    if mode!='agent':
        questions=[q for q in questions if not q.get('parent')]
    if small:
        rows=rows[:2]+[r for r in rows if r['id'] in ('S001','S046')]
        questions=[q for q in questions if q['id'] in ['Q01','Q41','Q56','Q57']]
    if len(set(r['id'] for r in rows))!=len(rows):
        raise ValueError('duplicate ID')
    with zipfile.ZipFile(path,'x') as z:
        for row in rows:
            i=row['id']
            p=local_image(row)
            b=p.read_bytes()
            if hashlib.sha256(b).hexdigest()!=row['sha256']:
                raise ValueError('checksum '+i)
            z.writestr(i+'.jpg',b)
        prompts=[{k:q[k] for k in ('id','text','parent') if k in q} for q in questions]
        z.writestr('run.json',json.dumps(dict(mode=mode,queries=prompts,count=len(rows)),ensure_ascii=False))
    return questions


def device_info(adb, physical):
    """采集无序列号设备信息。真机必须显式传入 --physical。"""
    def prop(name):
        return adb('shell','getprop',name,timeout=12).decode().strip()
    emulator=any(prop(k)=='1' for k in ['ro.kernel.qemu','ro.boot.qemu'])
    if physical==emulator:
        raise ValueError('设备类型与 --physical 不一致')
    info={k:prop('ro.'+v) for k,v in dict(model='product.model',abi='product.cpu.abi',
          sdk='build.version.sdk',android='build.version.release',soc='soc.model').items()}
    if not all(info.get(k) for k in ('model','sdk','abi')):
        raise ValueError('缺少设备标识')
    info['platform']='physical' if physical else 'emulator'
    mem=adb('shell','cat','/proc/meminfo',timeout=12).decode()
    info['ram_kib']=int(re.search(r'MemTotal:\s+(\d+)',mem)[1])
    info['cores']=adb('shell','cat','/sys/devices/system/cpu/present').decode().strip()
    info['screen']=adb('shell','wm','size').decode().strip()
    # 只读 APK 文件摘要，避免混用旧版本，不记录应用或设备目录。
    for suffix in ('','.test'):
        apk=adb('shell','pm','path',PKG+suffix).decode().splitlines()
        if not apk or not re.fullmatch(r'package:/[\w./=+~-]+\.apk',apk[0]):
            raise ValueError('请先安装对应版本的 Debug 和 AndroidTest APK')
        digest=adb('shell','sha256sum',apk[0][8:]).decode().split()[0]
        if not re.fullmatch('[0-9a-f]{64}',digest):
            raise ValueError('无法核对设备上的 APK 摘要')
        info['apk'+suffix]=digest
    return info


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--serial',required=True)
    parser.add_argument('--physical',action='store_true',help='仅指定真机，默认只允许模拟器')
    parser.add_argument('--mode',choices=['field','hybrid','image','text','no_rerank','vlm','agent'],default='field')
    parser.add_argument('--smoke',action='store_true')
    args=parser.parse_args()
    if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._:-]*',args.serial) or (args.serial.startswith('emulator-')==args.physical):
        raise SystemExit('请明确指定设备序列号和类型')
    def adb(*argv,**opts):
        return subprocess.run(['adb','-s',args.serial,*argv],check=True,stdout=subprocess.PIPE,**opts).stdout
    if PROFILE!='v1':
        version=json.loads((DATA/'version.json').read_bytes())
        for name,expected in version['files'].items():
            if hashlib.sha256((DATA/name).read_bytes()).hexdigest()!=expected:
                raise ValueError('评测版本不匹配 '+name)
    info=device_info(adb,args.physical)
    token=uuid.uuid4().hex[:12]
    out=WORK/token
    out.mkdir(parents=True)
    print('run',out,info['platform'],info['model'],args.mode,PROFILE,flush=True)
    meta=dict(smoke=args.smoke,mode=args.mode,profile=PROFILE,device=info)
    for key,name in [('dataset','manifest.csv'),('queries','queries.json'),('truth','ground_truth.json'),('pairs','pairs.json')]:
        if (DATA/name).exists():
            meta[key]=hashlib.sha256((DATA/name).read_bytes()).hexdigest()
    (out/'meta.json').write_text(json.dumps(meta,indent=2),encoding='utf8')
    archive=out/'input.zip'
    questions=pack(archive,args.mode,args.smoke)
    sub='files/lifestyle-'+token
    def app(*argv,**opts):
        return adb('shell','-T','run-as',PKG,*argv,**opts)
    app('mkdir',sub)
    try:
        # 二进制直接写入应用私有目录，不在公共临时目录留副本。
        with archive.open('rb') as source:
            app('sh','-c',"'cat > "+sub+"/input.zip'",stdin=source,timeout=300)
        if app('sha256sum',sub+'/input.zip').split()[0].decode()!=hashlib.sha256(archive.read_bytes()).hexdigest():
            raise ValueError('transfer checksum')
        log=adb('shell','am','instrument','-w','-e','class',PKG+'.LifestylePocTest','-e','lifestyle',token,
                PKG+'.test/androidx.test.runner.AndroidJUnitRunner')
        (out/'test.log').write_bytes(log)
        if b'OK (1 test)' not in log:
            raise RuntimeError('测试未完成，请查看本地 test.log')
        data=adb('exec-out','run-as',PKG,'cat',sub+'/output.jsonl')
        results=[json.loads(line) for line in data.splitlines()]
        if [r['id'] for r in results[1:]]!=[q['id'] for q in questions]:
            raise ValueError('incomplete')
        (out/'output.jsonl').write_bytes(data)
        print(results[0],len(questions),'errors',sum('error' in r for r in results))
    finally:
        # 仅清理本次独占目录中的评测文件。
        try:
            app('rm','-f',sub+'/input.zip',sub+'/output.jsonl')
            app('rmdir',sub)
        except subprocess.SubprocessError:
            print('连接异常，请检查本次临时目录',sub)
        archive.unlink(missing_ok=True)
    if not args.smoke:
        from score import evaluate
        evaluate(out)


if __name__=='__main__':
    main()
