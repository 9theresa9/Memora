#!/usr/bin/env python3
"""Synthetic PTY acceptance. Secrets are generated at runtime, held only in memory and never logged."""
import argparse, errno, hashlib, json, os, pathlib, pty, re, secrets, select, signal, stat, subprocess, tempfile, time, zipfile

parser=argparse.ArgumentParser()
parser.add_argument('--jar',required=True)
parser.add_argument('--java',required=True)
parser.add_argument('--report',default=str(pathlib.Path(tempfile.gettempdir())/'encrypted-cli-smoke-report.json'))
args=parser.parse_args()
jar=pathlib.Path(args.jar).resolve()
java=str(pathlib.Path(args.java).resolve())
initial_jar_hash=hashlib.sha256(jar.read_bytes()).hexdigest()
setup_password=secrets.token_urlsafe(36)
backup_passphrase=secrets.token_urlsafe(36)
wrong_passphrase=secrets.token_urlsafe(36)
all_secrets=[setup_password,backup_passphrase,wrong_passphrase]
results=[]

def record(name,**details):
    item={'check':name,'passed':True,**details};results.append(item)
    print(json.dumps(item),flush=True)

def cli(name,database,command,prompts,expected,success=True,extra=()):
    commandline=[java,'-jar',str(jar),'--spring.profiles.active=legacy-h2',
        '--spring.datasource.url=jdbc:h2:file:'+str(database)+';DB_CLOSE_ON_EXIT=FALSE',
        '--spring.datasource.username=journal','--spring.datasource.password=',
        '--journal.photos.directory='+str(database.parent/'photos'),
        '--journal.command='+command,*extra]
    started=time.monotonic();pid,fd=pty.fork()
    if pid==0:
        os.execv(java,commandline)
    output=bytearray();position=0;sent=0;status=None;terminal_closed=False
    try:
        while time.monotonic()-started<120:
            if terminal_closed:
                # EOF/EIO means the terminal closed, not necessarily that the child was reaped.
                # Keep waiting inside the original bounded deadline instead of killing a child
                # that is just finishing normal process shutdown.
                time.sleep(0.05)
                ready=[]
            else:
                ready,_,_=select.select([fd],[],[],0.2)
            if ready:
                try:
                    chunk=os.read(fd,65536)
                    if not chunk:terminal_closed=True
                    else:output.extend(chunk)
                except OSError as error:
                    if error.errno==errno.EIO:terminal_closed=True
                    else:raise
                if len(output)>8*1024*1024:raise RuntimeError(name+' exceeded the bounded transcript size')
                while sent<len(prompts):
                    marker,value=prompts[sent];index=output.find(marker.encode(),position)
                    if index<0:break
                    position=index+len(marker.encode());os.write(fd,(value+'\n').encode());sent+=1
            exited,current=os.waitpid(pid,os.WNOHANG)
            if exited:
                status=current
                # Drain terminal output after process exit before testing expected completion text.
                while not terminal_closed and select.select([fd],[],[],0)[0]:
                    try:
                        chunk=os.read(fd,65536)
                        if not chunk:break
                        output.extend(chunk)
                    except OSError:break
                    if len(output)>8*1024*1024:raise RuntimeError(name+' exceeded the bounded transcript size')
                break
        if status is None:
            exited,status=os.waitpid(pid,os.WNOHANG)
            if not exited:
                os.kill(pid,signal.SIGKILL);os.waitpid(pid,0);status=signal.SIGKILL
                raise RuntimeError(name+' exceeded the bounded command timeout')
        code=os.waitstatus_to_exitcode(status)
        content=bytes(output).decode('utf-8','replace')
        if any(secret in content for secret in all_secrets):
            raise RuntimeError(name+' unexpectedly echoed a synthetic secret; no transcript was saved')
        if sent!=len(prompts) or (code==0)!=success or expected not in content:
            safe=content
            for secret in all_secrets:safe=safe.replace(secret,'[redacted]')
            exceptions=[line.strip() for line in safe.splitlines() if 'Exception:' in line or 'Caused by:' in line]
            raise RuntimeError(f'{name}: exit={code}, prompts={sent}/{len(prompts)}, expected_result={expected!r}; '+'; '.join(exceptions[-3:]))
        record(name,exit_code=code,prompts=sent,seconds=round(time.monotonic()-started,2))
    finally:
        if status is None:
            exited,_=os.waitpid(pid,os.WNOHANG)
            if not exited:
                os.kill(pid,signal.SIGKILL);os.waitpid(pid,0)
        os.close(fd)
        output.clear()

with tempfile.TemporaryDirectory(prefix='jianzhang-cli-synthetic-') as temporary:
    root=pathlib.Path(temporary);os.chmod(root,0o700)
    source=root/'source'/'journal';target=root/'target'/'journal';wrong_target=root/'wrong-target'/'journal'
    for db in (source,target,wrong_target):db.parent.mkdir(mode=0o700)
    encrypted=root/'synthetic.jzb'
    with zipfile.ZipFile(jar) as packaged:
        matches=[name for name in packaged.namelist() if re.fullmatch(r'BOOT-INF/lib/h2-[^/]+\.jar',name)]
        if len(matches)!=1:raise RuntimeError('Expected exactly one packaged H2 driver')
        h2=root/'h2.jar';h2.write_bytes(packaged.read(matches[0]));os.chmod(h2,0o600)
    def users(database):
        process=subprocess.run([java,'-cp',str(h2),'org.h2.tools.Shell','-url','jdbc:h2:file:'+str(database)+';DB_CLOSE_ON_EXIT=FALSE','-user','journal','-password','','-sql','SELECT COUNT(*) AS USER_COUNT FROM users'],capture_output=True,text=True,timeout=30)
        if process.returncode:raise RuntimeError('Synthetic H2 count check failed')
        count=re.search(r'USER_COUNT\s+(\d+)',process.stdout)
        if count is None:raise RuntimeError('Synthetic H2 count result missing')
        return int(count.group(1))
    prompt='Snapshot passphrase (14–1024 characters; hidden): '
    cli('create synthetic source owner',source,'create-owner',[
        ('账号名（3–80 位字母、数字、点、下划线或短横线）: ','synthetic-cli-owner'),
        ('密码（至少 14 个字符；不会显示）: ',setup_password),('再次输入密码: ',setup_password)],'账号已创建')
    assert users(source)==1
    cli('interactive encrypted backup',source,'backup-encrypted',[(prompt,backup_passphrase),('Confirm snapshot passphrase: ',backup_passphrase)],'Encrypted full snapshot generated and locally authenticated',extra=['--journal.backup-path='+str(encrypted)])
    assert stat.S_IMODE(encrypted.stat().st_mode)==0o600
    digest=hashlib.sha256(encrypted.read_bytes()).digest()
    record('encrypted destination has mode0600 and exists',bytes=encrypted.stat().st_size)
    cli('verify occupied source ignores apply flag',source,'verify-encrypted',[(prompt,backup_passphrase)],'Cryptographic and content verification passed',extra=['--journal.restore-path='+str(encrypted),'--journal.restore-apply=true'])
    assert users(source)==1
    cli('restore dry run',target,'restore-encrypted',[(prompt,backup_passphrase)],'Dry-run passed',extra=['--journal.restore-path='+str(encrypted)])
    assert users(target)==0
    record('dry run leaves target application content empty')
    cli('restore apply',target,'restore-encrypted',[(prompt,backup_passphrase)],'Authenticated full snapshot restored into the empty target database',extra=['--journal.restore-path='+str(encrypted),'--journal.restore-apply=true'])
    assert users(target)==1
    cli('occupied restore refused',target,'restore-encrypted',[(prompt,backup_passphrase)],'Restore requires an empty target database',success=False,extra=['--journal.restore-path='+str(encrypted),'--journal.restore-apply=true'])
    assert users(target)==1
    cli('wrong passphrase refused before content writes',wrong_target,'restore-encrypted',[(prompt,wrong_passphrase)],'Encrypted snapshot authentication failed',success=False,extra=['--journal.restore-path='+str(encrypted),'--journal.restore-apply=true'])
    assert users(wrong_target)==0
    cli('encrypted destination overwrite refused',source,'backup-encrypted',[(prompt,backup_passphrase),('Confirm snapshot passphrase: ',backup_passphrase)],'existing files are never overwritten',success=False,extra=['--journal.backup-path='+str(encrypted)])
    assert hashlib.sha256(encrypted.read_bytes()).digest()==digest
    record('occupied target and existing encrypted destination remained unchanged')
record('private synthetic databases driver and encrypted fixture removed')
if hashlib.sha256(jar.read_bytes()).hexdigest()!=initial_jar_hash:raise RuntimeError('JAR changed during acceptance')
report={'jar_sha256':initial_jar_hash,'checks':results,'synthetic_only':True,'passphrases_saved':False}
fd=os.open(args.report,os.O_CREAT|os.O_TRUNC|os.O_WRONLY,0o600)
with os.fdopen(fd,'w') as output:json.dump(report,output,indent=2)
print('Report: '+args.report,flush=True)
