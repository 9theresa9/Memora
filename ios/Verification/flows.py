from playwright.sync_api import sync_playwright
import time,sys,traceback
base='http://127.0.0.1:'+sys.argv[1]+'/'
name=sys.argv[2]
p=sync_playwright().start()
b=p.chromium.launch(executable_path='/usr/bin/chromium')
page=b.new_page(viewport={'width':760,'height':1060},has_touch=True)
page.set_default_timeout(6500)
page.on('pageerror',lambda err:print("ERROR",err))
page.on('console',lambda m:print("warning",m.text[:120]) if m.type in ('warning','error') else None)
start=time.time()
def log(*msg):print(round(time.time()-start,2),*msg,flush=True)
def txt():return f.locator('body').inner_text()
def see(*words):
 t=txt()
 assert all(x in t for x in words),(words,t[:600])
 log('PASS',*words)
def shot(s):page.screenshot(path=name+s+'.png')
def play(*actions):
 for a in actions:
  log(a)
  if type(a)==tuple:
   a,i=a
  else:i=0
  if a[0]=='!': see(a[1:])
  elif a[0]=='#':shot(a[1:])
  elif a[0] in '@%':
   loc=f.locator('input' if a[0]=='@' else 'textarea').nth(i)
   loc.fill(a[1:]);page.wait_for_timeout(260)
   assert loc.input_value()==a[1:]
  elif a[0]=='~':page.wait_for_timeout(int(a[1:]))
  else:
   loc=f.get_by_text(a,exact=True).nth(i)
   loc.click()
   page.wait_for_timeout(560)
def launch():
 global f,root
 page.goto(base)
 page.wait_for_timeout(4500)
 root=next(frame for frame in page.frames if frame.locator('select').count()); f=page.frames[-1]
 f.get_by_text("轻 触 翻 开",exact=False).first.wait_for(timeout=30000)
 page.wait_for_timeout(850)
 page.touchscreen.tap(379,516)
 f.get_by_text("轻 触 翻 开",exact=False).first.wait_for(state='hidden',timeout=12000)
 page.wait_for_timeout(1200)
 play('以「海风」登录体验')
 f.get_by_text('经历与相册',exact=True).first.wait_for(timeout=10000)
 see('我的人生书册','经历与相册')
def run():
 launch()
 if name=='life':
  play('＋ 写一页','@六月测试','%海面风平浪静。','白帆','暮色','!照片   2 / 6','保存','~1300','#saved','!六月测试','!查看照片 2 / 2','查看照片 1 / 2','下一张 ›','!暮色','‹ 上一张','移除照片','确认','!恢复照片 1','恢复照片 1','!查看照片 2 / 2','编辑经历','@七月测试','保存','!七月测试','☆ 珍藏','!取消珍藏','移入回收站','确认','整理','回收站','恢复经历','!已恢复')
 if name=='frag':
  play('片段箱','＋ 记一个片段','%黄昏车站','青山','月夜','保存','!查看照片 2 / 2','编辑片段','%黄昏车站晚点','保存','!黄昏车站晚点','整理为经历','@车站的风','沿海的日子','确认整理','!已整理 · 车站的风','!查看照片 2 / 2','移入回收站','确认','片段回收站','黄昏车站晚点','恢复片段','回到片段箱','黄昏车站晚点','已整理 · 车站的风','!查看照片 2 / 2','!黄昏车站晚点')
 if name=='note':
  play('✧  等一艘白帆','＋ 补写一则感悟','%这一次，我记得船帆的颜色。','保存','!这一次，我记得船帆的颜色。','当时与现在','!想让这一天再长一些。','感悟 2  ·  2026-08-01','!望远镜','感悟 1  ·  本次体验','!这一次，我记得船帆的颜色。','翻开原经历','!爸爸说')
 if name=='timeline':
  play('沿海的日子','!1  /  6','下一页 ›','!2  /  6',('读完整这一页  ›',1),'!晚风里的旧唱片','‹  返回','!2  /  6','‹ 上一页','!1  /  6','时间目录','借来的黄雨伞','!5  /  6','本章简介与感悟','＋ 补写一则感悟','%最新感悟','保存','!最新感悟','整理这一章','@途中的日子','保存','!途中的日子','‹  返回','‹  返回','＋ 新章','@新春',('@2025',1),'这一章还在继续','保存','!新春','!至今')
 if name=='day':
  play('经历与相册','列表','查找与筛选','@白帆',('@2025-02-29',1),'!请填写有效的年月日',('@2026-06-12',1),'查找','!没有找到','查找与筛选',('@2026-06-21',1),'查找','!共 1 段','✧  等一艘白帆','!爸爸说','‹  返回','!共 1 段','清除筛选','!共 12 段')
 if name=='search':
  play('经历与相册','列表','下一页 ›','!第 2 页','‹ 上一页','查找与筛选','@白帆',('@2026-06-21',1),('@2026',2),'旅行与远方','沿海的日子','只看珍藏','查找','!共 1 段','!等一艘白帆','查找与筛选','@不存在','查找','!没有找到','清除筛选','!共 12 段','相册','‹  返回','年度回望','!6 段经历','‹ 上一年','!2025','!搬家的那天','搬家的那天','‹  返回','!2025','下一年 ›','!2026','下一年 ›','!这一年还没有')
 if name=='topic':
  play('人生专题','新建专题','@天气册','%晴天和雨天','＋ 等一艘白帆','＋ 借来的黄雨伞','上移','保存','!天气册')
  assert txt().index('借来的黄雨伞')<txt().index('等一艘白帆')
  play('✧  借来的黄雨伞','编辑经历','@新的黄雨伞','保存','‹  返回','!新的黄雨伞','✧  新的黄雨伞','移入回收站','确认','!原经历暂不可用','整理专题','移除','保存','!等一艘白帆')
 if name=='draft':
  play('＋ 写一页','@带图草稿','%草稿正文','白帆','暂存文字并返回','文字草稿','带图草稿','!草稿正文','查看并恢复','!照片   0 / 6','保存','!带图草稿','‹  返回','!没有待恢复','‹  返回','片段箱','＋ 记一个片段','%单句','暂存文字并返回','‹  返回','文字草稿','单句','丢弃','确认','!没有待恢复')
 if name=='safety':
  play('整理','个人内容导出','生成模拟清单','!等一艘白帆','查看生成记录','!模拟清单','‹  返回','‹  返回','登录会话','结束此会话','确认','!当前会话')
  assert '结束此会话' not in txt()
  play('‹  返回','安全记录','!撤销会话','!生成模拟清单','‹  返回','退出登录','确认','!以「海风」登录体验')
  assert '等一艘白帆' not in txt()
  play('以「海风」登录体验','!经历与相册')
 if name=='accounts':
  play('整理','登录会话','结束其他会话','确认','!当前会话','结束当前会话','确认','!以「海风」登录体验','用空白账号「山岚」体验','!还没有章节')
  assert '沿海的日子' not in txt()
  play('＋ 写一页','@单独记录','%第二本','保存','!第二本','‹  返回','整理','退出登录','确认','以「海风」登录体验','!沿海的日子')
  assert '单独记录' not in txt()
  play('经历与相册','查找与筛选','@单独记录','查找','!共 0 段')
 if name=='fields':
  play('＋ 写一页','保存','!请先写下正文。','%一段日期','日',('@2026-02-29',1),'!请按所选精度填写','月','!照片   0 / 6','白帆','暮色','青山','薄雾','晴昼','月夜','!照片   6 / 6','取消全部选择','!照片   0 / 6','工作与事业','珍藏这个时刻',('@船港',2),('@快乐',3),('@旅行',4),'沿海的日子','保存','!2026-02','!工作与事业','!快乐','!船港','!旅行','!取消珍藏','编辑经历','@修改后取消','取消','确认','!未命名的经历')
 if name=='small':
  page.set_viewport_size({'width':320,'height':568})
  root.locator('select').first.select_option(label='Full window')
  page.wait_for_timeout(750)
  play('#home','沿海的日子','#t1','下一页 ›','!2  /  6','‹ 上一页','!1  /  6','‹  返回','＋ 写一页','%短屏录入','保存','!短屏录入','‹  返回')
  page.set_viewport_size({'width':568,'height':320})
  page.wait_for_timeout(550)
  play('沿海的日子','~900','#t2','下一页 ›','!2  /  6','‹ 上一页','!1  /  6')
 if name=='motion':
  play('沿海的日子')
  def slide(direction):
   x=262 if direction==1 else 484
   page.mouse.move(x,370);page.mouse.down()
   page.mouse.move(x+direction*200,370,steps=8);page.mouse.up()
   page.wait_for_timeout(870)
  slide(-1);see("2  /  6")
  slide(1);see("1  /  6")
  root.locator("select").first.select_option(label="Foldable")
  root.get_by_text("View",exact=True).click()
  root.get_by_text("Rotate",exact=True).click()
  page.wait_for_timeout(600)
  play('#fold','下一页 ›','!2  /  6','‹ 上一页','!1  /  6')
  root.get_by_text("Reload",exact=True).click()
  page.wait_for_timeout(4600)
  frame=page.frames[-1]
  assert '以「海风」登录体验' in frame.locator('body').inner_text() and frame.locator('button').last.bounding_box()['width']>100
  log("PASS RELOAD")
 if name=='refs':
  play('人生专题','写给夏天','✧  等一艘白帆','移入回收站','确认','!原经历暂不可用','‹  返回','‹  返回','整理','回收站','恢复经历','‹  返回','‹  返回','人生专题','写给夏天','!等一艘白帆')
  assert '原经历暂不可用' not in txt()
 if name=='topicdraft':
  play('人生专题','新建专题','@夏日')
  play(('@帆',1),'＋ 等一艘白帆',('@',1),'＋ 借来的黄雨伞','上移','下移','暂存文字并返回','‹  返回','文字草稿','夏日','查看并恢复','!等一艘白帆','保存','!夏日','!借来的黄雨伞')
 if name=='morefrag':
  play('片段箱','在旧书里捡到一张去海边的车票。','查看照片 1 / 1','移除照片','确认','!恢复照片 1','恢复照片 1','!查看照片 1 / 1','‹  返回','＋ 记一个片段','%片段测试','暂存文字并返回','‹  返回','文字草稿','片段测试','查看并恢复','保存','!片段测试')
 if name=='recovery':
  play('文字草稿')
  for title in ['待核对经历','待核对片段']:
   play(title,'查看并恢复','!先核对服务器上的记录','!原提交带有照片')
   assert not any(line in ['保存','按原提交键重试','暂存文字并返回'] for line in txt().splitlines())
   log('PASS',title,'无纯文字重试、保存或覆盖入口')
   play('取消','确认')
 if name=='retain':
  play('片段箱','在旧书里捡到一张去海边的车票。','整理为经历','@车票往事','沿海的日子','确认整理','!已整理 · 车票往事','!查看照片 1 / 1','移入回收站','确认','‹  返回','经历与相册','查找与筛选','@车票往事','查找','!共 1 段','车票往事','!查看照片 1 / 1','!旧书里','‹  返回','‹  返回','片段箱','片段回收站','在旧书里捡到一张去海边的车票。','恢复片段','回到片段箱','在旧书里捡到一张去海边的车票。','!查看照片 1 / 1','已整理 · 车票往事','!查看照片 1 / 1')
 if name=='origins':
  play('‹  合上书','!轻 触 翻 开')
  page.mouse.click(380,426);page.wait_for_timeout(900)
  play('全部时间轴','!1  /  12','筛选','@白帆','查找','!1  /  1','读完整这一页  ›','!爸爸说','‹  返回','!1  /  1')
try:
 run();log('FINISHED')
except Exception:
 traceback.print_exc(limit=2)
 try:shot('fail');print(txt()[:500])
 except Exception:pass
 raise
finally:b.close();p.stop()
