"""生成初始标签和待审核题。已审核文件禁止直接覆盖。"""
from prepare import DATA, dump, csv

questions=[]
truth={}
with (DATA/'manifest.csv').open(encoding='utf8') as f:
    photos={r['id']:set(r['tags'].split('|')) for r in csv.DictReader(f) if r['url']}


def add(group,text,ids,basis,answer='',parent=''):
    key=f'Q{len(questions)+1:02}'
    q=dict(id=key,group=group,text=text,split='dev' if len(questions)%5==0 else 'test')
    if parent:
        q.update(parent=parent,split=questions[-1]['split'])
    questions.append(q)
    truth[key]=dict(ids=ids,basis=basis,answer=answer)
    return key


def tagged(*tags):
    return [i for i,v in photos.items() if set(tags)<=v]


if __name__=='__main__':
    if (DATA/'ground_truth.json').exists():
        raise SystemExit('已有标注，请先人工核对版本')
    for name,zh in zip('pizza cake sandwich banana donut cat dog horse bird cow bicycle car bus train boat laptop umbrella book skateboard suitcase'.split(),
                       '披萨 蛋糕 三明治 香蕉 甜甜圈 猫 狗 马 鸟 牛 自行车 汽车 公交车 火车 船 笔记本电脑 雨伞 书 滑板 行李箱'.split(),strict=True):
        add('single',zh,tagged(name),'coco')
    for name,zh in zip('bicycle dog horse skateboard surfboard umbrella bus train boat'.split(),
                       '自行车 狗 马 滑板 冲浪板 雨伞 公交车 火车 船'.split(),strict=True):
        add('pair',f'找出同时有人和{zh}的照片',tagged('person',name),'coco')
    add('pair','笔记本电脑和书同时出现',tagged('laptop','book'),'coco')
    for a,b,text in [('dog','person','只有狗没有人'),('car','bus','有汽车但没有公交车'),('bicycle','car','有自行车但没有汽车'),
                     ('pizza','person','有披萨但没有人'),('cat','laptop','有猫但没有笔记本电脑')]:
        add('exclude',text,[i for i in tagged(a) if b not in photos[i]],'pending')
    for text in ['月球上的咖啡馆','穿宇航服骑自行车的小狗','水下弹钢琴的人','雪山上的红色冰箱','紫色大象在打网球']:
        add('absent',text,[],'pending')
    for i,term in [(1,'青禾小组'),(7,'星桥社团'),(11,'桂花奶茶'),(15,'青柠果茶'),
        (18,'松月一日游'),(21,'GridNote'),(24,'ColorDeck'),(27,'星桥骑行攻略'),
        (31,'青禾电动车维修'),(35,'云谷电动车维修'),(36,'青禾银行'),(43,'松月学院'),
        (49,'澄江电影节'),(52,'星桥食堂'),(60,'云谷摄影展')]:
        # 关键词与问答任务分开，避免对未询问的数字评分。
        ids={49:[49,59],60:[50,60]}.get(i,[i])
        add('keyword',term,[f'S{x:03}' for x in ids],'fixture')
    for n,(name,event,place) in enumerate(zip('青禾 星桥 松月 澄江 云谷'.split(),'春日市集 音乐节 读书会 电影节 摄影展'.split(),'梧桐广场 湖滨公园 银杏礼堂 青竹书房 春晓剧院'.split())):
        poster=f'S{46+n:03}'
        parent=add('event',f'{name}{event}的活动海报在哪里？',[poster],'fixture')
        add('followup','这张海报上的活动时间和地点是什么？',[poster],'fixture',f'5月1{n}日|{place}',parent)
    dump('queries.json',questions)
    dump('ground_truth.json',truth)
    print([(k,len(v['ids'])) for k,v in truth.items() if not v['ids']])
