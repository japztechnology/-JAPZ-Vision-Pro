<?php
declare(strict_types=1);
date_default_timezone_set('UTC');
function config(): array {
    static $c;
    if ($c !== null) return $c;
    $file = getenv('JAPZ_CONFIG') ?: dirname(__DIR__).'/config.local.php';
    if (!is_file($file)) throw new RuntimeException('Configure the server first.');
    $c = require $file;
    if (!is_array($c)) throw new RuntimeException('Invalid configuration.');
    $url = parse_url((string)($c['base_url'] ?? ''));
    if (!isset($url['host']) || (($c['environment'] ?? '') !== 'development' && ($url['scheme'] ?? '') !== 'https')) throw new RuntimeException('Production requires HTTPS.');
    if (($c['environment'] ?? '') !== 'development' && empty($c['require_email_verification'])) throw new RuntimeException('Production requires verified customer email.');
    return $c;
}
function db(): PDO {
    static $db;
    if ($db) return $db;
    $path = config()['database'];
    if (!is_dir(dirname($path)) && !mkdir(dirname($path),0700,true)) throw new RuntimeException('Database folder unavailable.');
    $db = new PDO('sqlite:'.$path,null,null,[PDO::ATTR_ERRMODE=>PDO::ERRMODE_EXCEPTION,PDO::ATTR_DEFAULT_FETCH_MODE=>PDO::FETCH_ASSOC]);
    @chmod($path,0600);
    $db->exec('PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000;');
    $db->exec("
    CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY,email TEXT NOT NULL UNIQUE,name TEXT NOT NULL,password_hash TEXT NOT NULL,role TEXT NOT NULL CHECK(role IN ('master','customer')),enabled INTEGER NOT NULL DEFAULT 1,verified INTEGER NOT NULL DEFAULT 0,created_at INTEGER NOT NULL,last_login INTEGER,platform TEXT,app_version TEXT,auth_epoch INTEGER NOT NULL DEFAULT 0,plan_id INTEGER,expires_at INTEGER);
    CREATE UNIQUE INDEX IF NOT EXISTS one_master ON users(role) WHERE role='master';
    CREATE TRIGGER IF NOT EXISTS keep_master BEFORE DELETE ON users WHEN OLD.role='master' BEGIN SELECT RAISE(ABORT,'Master cannot be deleted'); END;
    CREATE TRIGGER IF NOT EXISTS protect_master BEFORE UPDATE ON users WHEN OLD.role='master' AND (NEW.role!='master' OR NEW.enabled!=1 OR NEW.verified!=1) BEGIN SELECT RAISE(ABORT,'Master cannot be disabled'); END;
    CREATE TABLE IF NOT EXISTS tokens(hash TEXT PRIMARY KEY,user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,purpose TEXT NOT NULL,expires INTEGER NOT NULL,epoch INTEGER NOT NULL);
    CREATE TABLE IF NOT EXISTS limits(key TEXT PRIMARY KEY,window INTEGER NOT NULL,hits INTEGER NOT NULL);
    CREATE TABLE IF NOT EXISTS audit(id INTEGER PRIMARY KEY,user_id INTEGER REFERENCES users(id) ON DELETE SET NULL,event TEXT NOT NULL,detail TEXT NOT NULL,created_at INTEGER NOT NULL);
    CREATE TABLE IF NOT EXISTS mail_log(id INTEGER PRIMARY KEY,recipient TEXT NOT NULL,kind TEXT NOT NULL,success INTEGER NOT NULL,created_at INTEGER NOT NULL);
    CREATE TABLE IF NOT EXISTS plans(id INTEGER PRIMARY KEY,name TEXT NOT NULL,currency TEXT NOT NULL,amount_minor INTEGER NOT NULL CHECK(amount_minor>=0),days INTEGER NOT NULL CHECK(days>0),country TEXT NOT NULL DEFAULT 'ALL',enabled INTEGER NOT NULL DEFAULT 1);
    CREATE TABLE IF NOT EXISTS payment_requests(id INTEGER PRIMARY KEY,user_id INTEGER NOT NULL REFERENCES users(id),plan_id INTEGER NOT NULL REFERENCES plans(id),amount_minor INTEGER NOT NULL,currency TEXT NOT NULL,days INTEGER NOT NULL,reference TEXT NOT NULL,status TEXT NOT NULL DEFAULT 'pending' CHECK(status IN ('pending','approved','rejected','refund_requested','refunded')),created_at INTEGER NOT NULL,reviewed_at INTEGER);
    CREATE UNIQUE INDEX IF NOT EXISTS unique_confirmed_reference ON payment_requests(currency,reference COLLATE NOCASE) WHERE status IN ('approved','refund_requested','refunded');
    CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY,value TEXT NOT NULL);
    INSERT OR IGNORE INTO settings(key,value) VALUES('payments_enabled','0');
    ");
    $columns=$db->query('PRAGMA table_info(users)')->fetchAll();
    if(!in_array('deleted_at',array_column($columns,'name'),true)){
        try{$db->exec('ALTER TABLE users ADD COLUMN deleted_at INTEGER');}
        catch(PDOException $e){if(!in_array('deleted_at',array_column($db->query('PRAGMA table_info(users)')->fetchAll(),'name'),true))throw $e;}
    }
    return $db;
}
function query(string $sql,array $args=[]): PDOStatement {$s=db()->prepare($sql);$s->execute($args);return $s;}
function one(string $sql,array $args=[]): ?array {$r=query($sql,$args)->fetch();return $r?:null;}
function all(string $sql,array $args=[]): array {return query($sql,$args)->fetchAll();}
function atomic(callable $fn): mixed {db()->exec('BEGIN IMMEDIATE');try{$r=$fn();db()->exec('COMMIT');return $r;}catch(Throwable $e){db()->exec('ROLLBACK');throw $e;}}
function now(): int {return time();}
function audit(?int $id,string $event,string $detail=''): void {query('INSERT INTO audit(user_id,event,detail,created_at) VALUES(?,?,?,?)',[$id,$event,substr($detail,0,200),now()]);}
function email_id(string $s): string {return strtolower(trim($s));}
function valid_email(string $s): bool {return strlen($s)<=254 && filter_var($s,FILTER_VALIDATE_EMAIL)!==false;}
function password_valid(string $p): bool {return strlen($p)>=12 && strlen($p)<=72 && !str_contains($p,"\0");}
function user(int $id): ?array {return one('SELECT * FROM users WHERE id=?',[$id]);}
function by_email(string $email): ?array {return one('SELECT * FROM users WHERE email=?',[email_id($email)]);}
function public_user(array $u): array {return array_intersect_key($u,array_flip(['id','email','name','role','enabled','verified','created_at','last_login','platform','app_version','plan_id','expires_at']));}
function rate(string $action,string $id,int $max=10,int $seconds=900): void {
    $key=hash('sha256',$action.'|'.$id);
    $allowed=atomic(function()use($key,$max,$seconds){
        $row=one('SELECT * FROM limits WHERE key=?',[$key]);$t=now();
        if(!$row || $row['window']+$seconds<=$t){query('INSERT INTO limits(key,window,hits) VALUES(?,?,1) ON CONFLICT(key) DO UPDATE SET window=excluded.window,hits=1',[$key,$t]);return true;}
        if($row['hits']>=$max)return false;
        query('UPDATE limits SET hits=hits+1 WHERE key=?',[$key]);return true;
    });
    if(!$allowed)throw new DomainException('Too many attempts. Try again later.');
}
function rate_request(string $action,string $email,int $max=10): void {rate($action.'-ip',$_SERVER['REMOTE_ADDR']??'cli',max(30,$max*3));rate($action.'-email',email_id($email),$max);}
function create_user(string $name,string $email,string $password,string $role='customer'): int {
    $email=email_id($email);$name=trim($name);
    if(!valid_email($email)||$name===''||strlen($name)>100||!password_valid($password))throw new DomainException('Enter a valid name, email and password of 12–72 bytes.');
    if(!in_array($role,['master','customer'],true))throw new LogicException('Invalid role.');
    try{query('INSERT INTO users(email,name,password_hash,role,verified,created_at) VALUES(?,?,?,?,?,?)',[$email,$name,password_hash($password,PASSWORD_DEFAULT),$role,$role==='master'||!config()['require_email_verification']?1:0,now()]);}
    catch(PDOException $e){if((string)$e->getCode()==='23000')throw new DomainException('Account already exists or Master is already configured.');throw $e;}
    return (int)db()->lastInsertId();
}
function master_create_customer(int $actor,string $name,string $email,string $password,string $confirm,bool $verified): int {
    $owner=user($actor);
    if(!$owner||$owner['role']!=='master'||!$owner['enabled']||!$owner['verified'])throw new DomainException('Master permission required.');
    if(!$verified)throw new DomainException('Confirm independently verified identity and email ownership.');
    if(!hash_equals($password,$confirm))throw new DomainException('Passwords do not match.');
    rate('master-create',(string)$actor,30);
    return atomic(function()use($actor,$name,$email,$password){
        $id=create_user($name,$email,$password,'customer');
        query('UPDATE users SET verified=1,enabled=1 WHERE id=?',[$id]);
        audit($actor,'Master created verified customer','#'.$id);
        return $id;
    });
}
function authenticate(string $email,string $password,string $platform='web',string $version=''): array {
    rate_request('login',$email,10);$u=by_email($email);
    // Always do a password verification, including unknown accounts.
    $hash=$u['password_hash']??'$2y$10$92IXUNpkjO0rOQ5byMi.Ye4oKoEa3Ro9llC/.og/at2uheWG/igi.';
    if(!password_verify($password,$hash)||!$u||!$u['enabled']||!$u['verified'])throw new DomainException('Sign-in failed. Check email, password, verification and account status.');
    if(!in_array($platform,['web','android','windows'],true))$platform='other';
    $version=preg_match('/^[0-9A-Za-z._-]{0,30}$/D',$version)?$version:'';
    query('UPDATE users SET last_login=?,platform=?,app_version=? WHERE id=?',[now(),$platform,$version,$u['id']]);audit((int)$u['id'],'Login',$platform.' '.$version);
    return user((int)$u['id']);
}
function issue_token(array $u,string $purpose,int $ttl): string {
    $raw=bin2hex(random_bytes(32));
    query('DELETE FROM tokens WHERE expires<?',[now()]);
    if($purpose!=='api')query('DELETE FROM tokens WHERE user_id=? AND purpose=?',[$u['id'],$purpose]);
    query('INSERT INTO tokens(hash,user_id,purpose,expires,epoch) VALUES(?,?,?,?,?)',[hash('sha256',$raw),$u['id'],$purpose,now()+$ttl,$u['auth_epoch']]);return $raw;
}
function token_user(string $raw,string $purpose,bool $consume=false): ?array {
    if(!preg_match('/^[a-f0-9]{64}$/D',$raw))return null;
    $hash=hash('sha256',$raw);
    $fn=function()use($hash,$purpose,$consume){$u=one('SELECT u.* FROM tokens t JOIN users u ON u.id=t.user_id WHERE t.hash=? AND t.purpose=? AND t.expires>=? AND t.epoch=u.auth_epoch AND u.enabled=1',[$hash,$purpose,now()]);if(!$u||($purpose==='api'&&!$u['verified']))return null;if($consume)query('DELETE FROM tokens WHERE hash=?',[$hash]);return $u;};
    return $consume?atomic($fn):$fn();
}
function mail_send(string $recipient,string $kind,string $subject,string $body): bool {
    $ok=false;
    try {
        $autoload=dirname(__DIR__).'/vendor/autoload.php';if(!is_file($autoload))throw new RuntimeException();
        require_once $autoload;$s=config()['smtp'];
        if(empty($s['host'])||empty($s['username'])||empty($s['password'])||!valid_email($s['from']))throw new RuntimeException();
        $m=new PHPMailer\PHPMailer\PHPMailer(true);$m->isSMTP();$m->Host=$s['host'];$m->Port=(int)$s['port'];$m->SMTPAuth=true;$m->Username=$s['username'];$m->Password=$s['password'];
        $m->SMTPSecure=$s['encryption']==='ssl'?'ssl':'tls';$m->Timeout=12;$m->CharSet='UTF-8';$m->setFrom($s['from'],$s['name']??'JAPZ Vision Pro');$m->addAddress($recipient);$m->Subject=$subject;$m->Body=$body;$m->send();$ok=true;
    }catch(Throwable $e){/* Never persist SMTP passwords, message bodies or reset links. */}
    query('INSERT INTO mail_log(recipient,kind,success,created_at) VALUES(?,?,?,?)',[$recipient,$kind,(int)$ok,now()]);return $ok;
}
function send_account_link(array $u,string $purpose): bool {
    $token=issue_token($u,$purpose,1800);$link=rtrim(config()['base_url'],'/').'/index.php?page='.$purpose.'&token='.rawurlencode($token);
    return mail_send($u['email'],$purpose,$purpose==='verify'?'Verify your JAPZ account':'Reset your JAPZ password',"Open this one-time link within 30 minutes:\n".$link."\nIf you did not request this, ignore the message.");
}
function register_customer(string $name,string $email,string $pass): int {
    rate_request('register',$email,5);$id=create_user($name,$email,$pass);audit($id,'Registered');
    $u=user($id);if(!$u['verified'])send_account_link($u,'verify');return $id;
}
function request_link(string $email,string $purpose): void {
    rate_request($purpose,$email,5);$u=by_email($email);
    if($u&&$u['role']==='customer'&&$u['enabled']&&($purpose==='verify'?!$u['verified']:(bool)$u['verified']))send_account_link($u,$purpose);
}
function set_password(array $u,string $password): void {
    if(!password_valid($password))throw new DomainException('Password must be 12–72 bytes.');
    query('UPDATE users SET password_hash=?,auth_epoch=auth_epoch+1 WHERE id=?',[password_hash($password,PASSWORD_DEFAULT),$u['id']]);query('DELETE FROM tokens WHERE user_id=?',[$u['id']]);audit((int)$u['id'],'Password changed');
}
function enabled_payments(): bool {return one("SELECT value FROM settings WHERE key='payments_enabled'")['value']==='1';}
function create_payment(array $u,int $plan,string $reference): int {
    if(!enabled_payments())throw new DomainException('Payments are disabled.');
    $p=one('SELECT * FROM plans WHERE id=? AND enabled=1',[$plan]);$reference=trim($reference);
    if(!$p||$p['amount_minor']<=0||strlen($reference)<3||strlen($reference)>120)throw new DomainException('Select a paid plan and enter the transaction reference.');
    rate('payments',(string)$u['id'],8,3600);
    query('INSERT INTO payment_requests(user_id,plan_id,amount_minor,currency,days,reference,created_at) VALUES(?,?,?,?,?,?,?)',[$u['id'],$p['id'],$p['amount_minor'],$p['currency'],$p['days'],$reference,now()]);return (int)db()->lastInsertId();
}
function review_payment(int $id,string $action,int $master): void {
    atomic(function()use($id,$action,$master){$p=one('SELECT * FROM payment_requests WHERE id=?',[$id]);if(!$p)throw new DomainException('Request not found.');
        if(in_array($action,['approved','rejected'],true)&&$p['status']==='pending'){
            if($action==='approved'){if(one("SELECT id FROM payment_requests WHERE currency=? AND reference=? COLLATE NOCASE AND status IN ('approved','refund_requested','refunded') AND id<>?",[$p['currency'],$p['reference'],$id]))throw new DomainException('This reference has already been confirmed.'); $u=user((int)$p['user_id']);if(!$u['enabled'])throw new DomainException('Customer disabled.');$base=$u['plan_id']===$p['plan_id']?max(now(),(int)$u['expires_at']):now();query('UPDATE users SET plan_id=?,expires_at=? WHERE id=?',[$p['plan_id'],$base+$p['days']*86400,$u['id']]);}
        }elseif($action==='refunded'&&$p['status']==='refund_requested'){
            // Refund is an external action. Recording it does not transfer money.
            // Do not automatically revoke stacked renewals. Membership review is separate.
        }else throw new DomainException('Invalid payment status change.');
        query('UPDATE payment_requests SET status=?,reviewed_at=? WHERE id=?',[$action,now(),$id]);audit($master,'Payment reviewed','#'.$id.' '.$action);
    });
}

function safe_checkout(): string {
    $url=(string)(config()['checkout_url']??'');$p=parse_url($url);
    return $p&&($p['scheme']??'')==='https'&&!empty($p['host'])&&!isset($p['user'])&&!isset($p['pass'])?$url:'';
}
function request_refund(array $u,int $id): void {
    $s=query("UPDATE payment_requests SET status='refund_requested' WHERE id=? AND user_id=? AND status='approved'",[$id,$u['id']]);
    if($s->rowCount()!==1)throw new DomainException('No eligible payment found.');
    audit((int)$u['id'],'Refund requested','#'.$id);
}

function edit_customer(int $id,string $name,int $actor):void {
    $admin=user($actor);if(!$admin||$admin['role']!=='master'||!$admin['enabled'])throw new DomainException('Master permission required.');
    $name=trim($name);if($name===''||strlen($name)>100)throw new DomainException('Enter a name of 1–100 bytes.');
    atomic(function()use($id,$name,$actor){$target=user($id);if(!$target||$target['role']!=='customer'||$target['deleted_at']!==null)throw new DomainException('Customer not found.');
        query('UPDATE users SET name=? WHERE id=?',[$name,$id]);audit($actor,'Customer name edited','#'.$id);});
}
function delete_customer(int $id,int $actor):void {
    $admin=user($actor);if(!$admin||$admin['role']!=='master'||!$admin['enabled'])throw new DomainException('Master permission required.');
    atomic(function()use($id,$actor){$target=user($id);if(!$target||$target['role']!=='customer'||$target['deleted_at']!==null)throw new DomainException('Customer not found.');
        if(one("SELECT id FROM payment_requests WHERE user_id=? AND status IN ('pending','refund_requested')",[$id]))throw new DomainException('Resolve pending transactions or refunds before deleting this customer.');
        // Keep a non-reusable ID and accounting references. Remove live identity and revoke sessions.
        $replacement='deleted-'.bin2hex(random_bytes(16)).'@example.invalid';
        query('UPDATE users SET name=?,email=?,password_hash=?,enabled=0,verified=0,auth_epoch=auth_epoch+1,deleted_at=?,last_login=NULL,platform=NULL,app_version=NULL,plan_id=NULL,expires_at=NULL WHERE id=?',['Deleted customer #'.$id,$replacement,password_hash(bin2hex(random_bytes(32)),PASSWORD_DEFAULT),now(),$id]);
        query('DELETE FROM tokens WHERE user_id=?',[$id]);query('DELETE FROM mail_log WHERE recipient=?',[$target['email']]);audit($actor,'Customer account deleted','#'.$id);
    });
}
