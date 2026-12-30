"""维护者生成固定中文合成夹具与标注。复现实验使用已入库的图片，无需重新绘制。"""
import csv, json, hashlib, os
from PIL import Image, ImageDraw, ImageFont
import qrcode
from prepare import WORK, DATA, PROFILE

names = '青禾 星桥 松月 澄江 云谷'.split()
places = '梧桐广场 湖滨公园 银杏礼堂 青竹书房 春晓剧院'.split()
food = '桂花奶茶 芋泥鲜奶 茉莉奶绿 红豆奶茶 青柠果茶'.split()
tools = 'GridNote PixelMap FlowType ColorDeck FontRoom'.split()
events = '春日市集 音乐节 读书会 电影节 摄影展'.split()
topics = '出行约定 活动邀约 订单消息 城市攻略 网页设计 骑行路线 维修名片 银行网点 体测通知 活动海报 点餐码 签到码'.split()


def content(i,n):
    x,p,f,t,e = names[n],places[n],food[n],tools[n],events[n]
    return [
        [x+'小组','周六去哪里集合？',p+'南门','早上九点，记得带相机'],
        [x+'社团',e+'在哪里办？',p,'我把海报也存下来了'],
        [x+'茶铺','您的订单已完成',f+'  一杯','取餐号 A10'+str(n)],
        [x+'一日游','上午  参观城市展厅','下午  漫步'+p,'建议乘坐地铁出行'],
        [x+'设计周刊','网页设计工具推荐',t,'快速编排网页布局'],
        [x+'骑行攻略','起点  河滨绿道','终点  '+p,'全程约 '+str(8+n)+' 公里'],
        [x+'电动车维修','换胎  检修  更换电池','电话  010-0000000'+str(n),p+'北侧'],
        [x+'银行','个人银行卡业务','营业时间  09:00 - 1'+str(5+n)+':00','周末休息'],
        [x+'学院','体测考试安排','地点  第'+str(n+1)+'体育馆','时间  10月1'+str(n)+'日'],
        [x+e,'活动时间  5月1'+str(n)+'日',p,'开放时间  14:00 - 18:00'],
        [x+'食堂','扫码点餐','餐桌号  '+str(11+n),'仅供模拟点餐'],
        [x+e,'扫码签到','请在入口出示凭证','活动入场登记']
    ][i]


def draw(path,i,n,lines):
    font=os.environ.get('DZ_FONT','C:/Windows/Fonts/msyh.ttc')
    color=['#156557','#19456b','#713850','#684622','#4a4789'][n]
    image=Image.new('RGB',(760,960),'#eff3f4')
    canvas=ImageDraw.Draw(image)
    canvas.rectangle((0,0,760,130),fill=color)
    def text(x,y,s,size,c):
        canvas.text((x,y),s,font=ImageFont.truetype(font,size),fill=c)
    text(42,32,lines[0],44,'white')
    text(44,166,topics[i],28,color)
    for j,line in enumerate(lines[1:]):
        y=244+j*116
        left=168 if i<3 and j==1 else 38
        canvas.rounded_rectangle((left,y,716,y+96),18,fill='#cfe9df' if left>38 else 'white')
        text(left+24,y+18,line,36,'#19324a')
    if i>=10:
        code=qrcode.make('https://example.invalid/'+('order' if i==10 else 'entry')+'/'+str(n))
        image.paste(code.resize((280,280),Image.Resampling.NEAREST),(240,592))
    text(42,894,'模拟资料   /   仅供测试',24,'#586d78')
    image.save(path,quality=94)


if __name__=='__main__':
    if PROFILE!='v1':
        raise SystemExit('只允许在 v1 模式维护合成图源文件')
    rows=json.loads((WORK/'rows.json').read_text(encoding='utf8'))
    (DATA/'synthetic').mkdir(exist_ok=True)
    for i,topic in enumerate(topics):
        for n in range(5):
            key=f'S{i*5+n+1:03}'
            path=DATA/'synthetic'/f'{key}.jpg'
            draw(path,i,n,content(i,n))
            rows.append(dict(id=key,group='synthetic',subject=topic,tags='',url='',source='synthetic/'+path.name,
                             license_id='',sha256=hashlib.sha256(path.read_bytes()).hexdigest()))
    with (DATA/'manifest.csv').open('w',encoding='utf8',newline='') as f:
        w=csv.DictWriter(f,fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)
