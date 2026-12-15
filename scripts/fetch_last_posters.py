# -*- coding: utf-8 -*-
import re, time, requests, pymysql
UA="Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
s=requests.Session(); s.headers.update({'User-Agent':UA,'Referer':'https://m.douban.com/'})
def norm(t): return re.sub(r'[《》\s:：·・]','',t or '').lower()
TARGETS=[(111,['树大招风'],2016),(201,['人生果实'],2017),(154,['纳尼亚传奇','纳尼亚传奇1'],2005),
         (208,['心灵奇旅'],2020),(210,['歌曲改变人生','再次出发之纽约遇见你'],2013)]
c=pymysql.connect(host='localhost',user='root',password='a1572817043',database='movie_db',charset='utf8mb4')
cur=c.cursor()
for mid,queries,year in TARGETS:
    done=False
    for q in queries:
        for attempt in range(3):
            try:
                r=s.get('https://m.douban.com/rexxar/api/v2/search/subjects',params={'q':q,'type':'movie','count':10},timeout=15)
                items=((r.json().get('subjects') or {}).get('items')) if r.status_code==200 else []
            except Exception as e:
                items=[]; print('err',q,e)
            cands=[(str((it.get('target') or {}).get('year') or ''),(it.get('target') or {}).get('id'),(it.get('target') or {}).get('cover_url'),(it.get('target') or {}).get('title')) for it in items]
            cands=[x for x in cands if str(x[1]).isdigit() and (norm(q) in norm(x[3]) or norm(x[3]) in norm(q))]
            exact=[x for x in cands if x[0]==str(year)]
            pick=exact[0] if exact else (cands[0] if cands else None)
            if pick:
                pid=re.search(r'/public/(p\d+\.jpg)',pick[2] or '')
                if pid:
                    pid=pid.group(1)
                    for host in ('img9','img3','img2','img1'):
                        d=s.get(f'https://{host}.doubanio.com/view/photo/l_ratio_poster/public/{pid}',timeout=25)
                        if d.status_code==200 and len(d.content)>20000:
                            open(f'backend/movie_uploads/db_{mid}.jpg','wb').write(d.content)
                            cur.execute("UPDATE movies SET poster_path=%s WHERE id=%s",(f'db_{mid}.jpg',mid))
                            c.commit(); print('OK',mid,q,pick[3],pick[0]); done=True; break
            if done: break
            print('retry',mid,q,attempt+1,'n=',len(cands)); time.sleep(90)
        if done: break
    if not done: print('MISS',mid,queries[0])
    time.sleep(20)
c.close()
