<?php
declare(strict_types=1);
require dirname(__DIR__).'/src/bootstrap.php';
function h(mixed $v): string {return htmlspecialchars((string)$v,ENT_QUOTES|ENT_SUBSTITUTE,'UTF-8');}
function url(string $page): string {return 'index.php?page='.rawurlencode($page);}
function go(string $page,string $message=''): never {$_SESSION['message']=$message;header('Location: '.url($page),true,303);exit;}
function form_start(string $action): void {echo '<form method="post"><input type="hidden" name="csrf" value="'.h($_SESSION['csrf']).'"><input type="hidden" name="action" value="'.h($action).'">';}
function field(string $name,string $label,string $type='text',string $value='',bool $required=true): void {echo '<label for="'.h($name).'">'.h($label).'</label><input id="'.h($name).'" name="'.h($name).'" type="'.h($type).'" value="'.h($value).'" '.($required?'required':'').' '.($type==='password'?'autocomplete="new-password"':'').'>';}
function button(string $label): void {echo '<button type="submit">'.h($label).'</button>';}
function stamp(mixed $time): string {return $time?gmdate('Y-m-d H:i',(int)$time).' UTC':'—';}
function money(int $minor,string $currency): string {return h($currency.' '.number_format($minor/100,2));}
function hidden(string $name,mixed $value):void{echo '<input type="hidden" name="'.h($name).'" value="'.h($value).'">';}
try{$c=config();db();}catch(Throwable $e){http_response_code(503);exit('JAPZ server is not configured. Complete the private server setup.');}
if($c['environment']!=='development'&&empty($_SERVER['HTTPS'])){http_response_code(403);exit('HTTPS required.');}
header('Cache-Control: no-store');header('Referrer-Policy: no-referrer');header('X-Content-Type-Options: nosniff');header('X-Frame-Options: DENY');
header("Content-Security-Policy: default-src 'none'; style-src 'self'; img-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'");
ini_set('session.use_strict_mode','1');ini_set('session.use_only_cookies','1');
session_name('JAPZVISION');session_set_cookie_params(['lifetime'=>0,'path'=>'/','secure'=>$c['environment']!=='development','httponly'=>true,'samesite'=>'Lax']);session_start();
$_SESSION['csrf']??=bin2hex(random_bytes(32));
$me=isset($_SESSION['id'])?user((int)$_SESSION['id']):null;
if(!$me||!$me['enabled']||!$me['verified']||($me['auth_epoch']??-1)!==($_SESSION['epoch']??-2)||now()-(int)($_SESSION['seen']??0)>1800){unset($_SESSION['id'],$_SESSION['epoch']);$me=null;}else $_SESSION['seen']=now();
$master=$me&&$me['role']==='master';
$page=(string)($_GET['page']??($me?($master?'dashboard':'customer'):'login'));
$error='';
if($_SERVER['REQUEST_METHOD']==='POST'){
    try {
        if(!hash_equals($_SESSION['csrf'],(string)($_POST['csrf']??'')))throw new DomainException('Session expired. Refresh the page.');
        $action=(string)($_POST['action']??'');
        $email=(string)($_POST['email']??'');
        if($action==='login'){
            $u=authenticate($email,(string)($_POST['password']??''));
            if(($page==='master')!==($u['role']==='master'))throw new DomainException('Use the correct account login.');
            session_regenerate_id(true);$_SESSION['id']=$u['id'];$_SESSION['epoch']=$u['auth_epoch'];$_SESSION['seen']=now();$_SESSION['csrf']=bin2hex(random_bytes(32));go($u['role']==='master'?'dashboard':'customer');
        }
        if($action==='register'){register_customer((string)($_POST['name']??''),$email,(string)($_POST['password']??''));go('login','Account created. Verify your email if required before signing in.');}
        if($action==='resend'||$action==='forgot'){request_link($email,$action==='resend'?'verify':'reset');go('login','If your account is eligible, an email will be sent.');}
        if($action==='verify'||$action==='reset'){
            $token=(string)($_POST['token']??'');$u=token_user($token,$action);
            if(!$u||$u['role']!=='customer')throw new DomainException('This link is invalid or expired.');
            if($action==='reset'&&!password_valid((string)($_POST['password']??'')))throw new DomainException('Password must be 12–72 bytes.');
            atomic(function()use($token,$action){$u=token_user($token,$action);if(!$u||$u['role']!=='customer')throw new DomainException('This link is invalid or expired.');
                query('DELETE FROM tokens WHERE hash=?',[hash('sha256',$token)]);
                if($action==='verify'){query('UPDATE users SET verified=1 WHERE id=?',[$u['id']]);audit((int)$u['id'],'Email verified');}
                else set_password($u,(string)$_POST['password']);
            });go('login',$action==='verify'?'Email verified. Sign in now.':'Password reset. Sign in now.');
        }
        if(!$me)throw new DomainException('Sign in first.');
        if($action==='logout'){audit((int)$me['id'],'Logout');$_SESSION=[];session_regenerate_id(true);go('login');}
        if($action==='change_password'){
            rate('change-password',(string)$me['id'],5);if(!password_verify((string)($_POST['old_password']??''),$me['password_hash']))throw new DomainException('Current password is incorrect.');atomic(fn()=>set_password($me,(string)($_POST['password']??'')));$_SESSION=[];session_regenerate_id(true);go($master?'master':'login','Password changed. Sign in again.');
        }
        if(!$master){
            if($action==='payment'){create_payment($me,(int)($_POST['plan_id']??0),(string)($_POST['reference']??''));go('customer','Payment reference submitted for manual verification.');}
            if($action==='refund'){request_refund($me,(int)($_POST['id']??0));go('customer','Refund request submitted.');}
            throw new DomainException('Master permission required.');
        }
        if($action==='master_create_customer'){
            master_create_customer((int)$me['id'],(string)($_POST['name']??''),$email,(string)($_POST['password']??''),(string)($_POST['password_confirm']??''),($_POST['confirm']??'')==='VERIFIED');
            go('customers','Customer account created. Sign in using the chosen JAPZ password.');
        }
        if($action==='edit_customer'){edit_customer((int)($_POST['id']??0),(string)($_POST['name']??''),(int)$me['id']);go('customers','Customer name updated.');}
        if($action==='delete_customer'){if(($_POST['confirm']??'')!=='DELETE')throw new DomainException('Type DELETE to confirm.');delete_customer((int)($_POST['id']??0),(int)$me['id']);go('customers','Customer deleted and sessions revoked. Historical transaction references retained.');}
        if($action==='toggle_user'){
            $id=(int)($_POST['id']??0);$u=user($id);if(!$u||$u['role']!=='customer'||$u['deleted_at']!==null)throw new DomainException('Customer not found.');
            atomic(function()use($u,$id,$me){query('UPDATE users SET enabled=?,auth_epoch=auth_epoch+1 WHERE id=?',[1-(int)$u['enabled'],$id]);query('DELETE FROM tokens WHERE user_id=?',[$id]);audit((int)$me['id'],'Customer status changed','#'.$id);});go('customers','Customer status updated; previous sessions revoked.');
        }
        if($action==='payments_toggle'){query("UPDATE settings SET value=? WHERE key='payments_enabled'",[enabled_payments()?'0':'1']);audit((int)$me['id'],'Payment setting changed');go('billing','Payment settings updated.');}
        if($action==='plan'){
            $name=trim((string)($_POST['name']??''));$currency=strtoupper(trim((string)($_POST['currency']??'')));$country=strtoupper(trim((string)($_POST['country']??'ALL')));$amount=(string)($_POST['amount']??'');$days=(int)($_POST['days']??0);
            if($name===''||strlen($name)>80||!in_array($currency,['AED','INR','USD','EUR','GBP'],true)||!preg_match('/^(ALL|[A-Z]{2})$/D',$country)||!preg_match('/^\d{1,7}(\.\d{1,2})?$/D',$amount)||$days<1||$days>3650)throw new DomainException('Invalid plan values.');
            query('INSERT INTO plans(name,currency,amount_minor,days,country) VALUES(?,?,?,?,?)',[$name,$currency,(int)round((float)$amount*100),$days,$country]);audit((int)$me['id'],'Plan created');go('billing','Plan created.');
        }
        if($action==='toggle_plan'){query('UPDATE plans SET enabled=1-enabled WHERE id=?',[(int)($_POST['id']??0)]);go('billing','Plan updated.');}
        if($action==='review'){review_payment((int)($_POST['id']??0),(string)($_POST['decision']??''),(int)$me['id']);go('billing','Payment review recorded.');}
        if($action==='test_mail'){rate('smtp-test',(string)$me['id'],4,3600);$ok=mail_send($me['email'],'test','JAPZ mail integration test','Your JAPZ mail service can send messages.');audit((int)$me['id'],'SMTP test',$ok?'Sent':'Failed');go('mail',$ok?'Test email sent.':'Test failed. Check private SMTP configuration and server outbound network.');}
        if($action==='send_customer_reset'){request_link($email,'reset');audit((int)$me['id'],'Customer reset requested');go('customers','If eligible, the reset email has been requested.');}
        throw new DomainException('Unknown operation.');
    }catch(DomainException $e){$error=$e->getMessage();}
    catch(Throwable $e){error_log('JAPZ web failure: '.get_class($e));$error='Operation failed. Check the server configuration.';}
}
if(in_array($page,['dashboard','customers','billing','mail','logs'],true)&&!$master){$page=$me?'customer':'master';}
if($page==='customer'&&(!$me||$master))$page=$master?'dashboard':'login';
if($me&&in_array($page,['login','master','register','forgot','resend'],true))$page=$master?'dashboard':'customer';
$message=$_SESSION['message']??'';unset($_SESSION['message']);
?><!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>JAPZ Vision Pro</title><link rel="stylesheet" href="style.css"></head><body>
<header><strong>JAPZ VISION PRO</strong><span><?= $master?'PRIMARY MASTER CONSOLE':($me?'CUSTOMER PORTAL':'CENTRAL ACCOUNT SERVICE') ?></span><?php if($me){form_start('logout');button('Sign out');echo '</form>';}else{?><a href="<?=url('master')?>">Master login</a><?php }?></header>
<main>
<?php if($error||$message):?><div class="message"><?=h($error?:$message)?></div><?php endif;?>
<?php if(!$me):?>
<div class="auth panel hero">
<?php if($page==='register'):?><h1>Create customer account</h1><p class="muted">Your own private JAPZ workspace. Use a separate password, not your Gmail password.</p><?php form_start('register');field('name','Full name');field('email','Email','email');field('password','Password (12–72 bytes)','password');button('Create account');echo '</form>';?>
<?php elseif(in_array($page,['forgot','resend'],true)):?><h1><?= $page==='forgot'?'Reset password':'Resend verification' ?></h1><?php form_start($page);field('email','Email','email');button('Send email');echo '</form>';?>
<?php elseif(in_array($page,['verify','reset'],true)):?><h1><?= $page==='verify'?'Verify email':'Set new password' ?></h1><?php form_start($page);hidden('token',$_GET['token']??'');if($page==='reset')field('password','New password (12–72 bytes)','password');button($page==='verify'?'Verify account':'Reset password');echo '</form>';?>
<?php else:?><h1><?=$page==='master'?'Primary Master sign in':'Welcome to JAPZ'?></h1><p class="muted"><?=$page==='master'?'Private owner administration.':'Sign in to your central customer account.'?></p><?php form_start('login');field('email','Email','email');field('password','JAPZ password','password');button('Sign in');echo '</form>';if($page!=='master'){?><p><a href="<?=url('register')?>">Create account</a> · <a href="<?=url('forgot')?>">Forgot password</a> · <a href="<?=url('resend')?>">Verify email</a></p><?php }endif;?>
<p><a href="<?=url('login')?>">Customer login</a></p></div>
<?php elseif($master):?>
<nav class="nav"><?php foreach(['dashboard'=>'Dashboard','customers'=>'Customers','billing'=>'Payments & plans','mail'=>'Email integration','logs'=>'Activity log','password'=>'Password'] as $k=>$v):?><a href="<?=url($k)?>"><?=h($v)?></a><?php endforeach;?></nav>
<?php if($page==='dashboard'):?>
<div class="panel hero"><h1>Welcome, <?=h($me['name'])?></h1><p>Primary Master · Central customer administration</p><small>Customer camera credentials and video are not collected.</small></div>
<div class="grid"><?php foreach(['Customers'=>"SELECT COUNT(*) AS n FROM users WHERE role='customer' AND deleted_at IS NULL",'Enabled customers'=>"SELECT COUNT(*) AS n FROM users WHERE role='customer' AND deleted_at IS NULL AND enabled=1",'Verified emails'=>"SELECT COUNT(*) AS n FROM users WHERE role='customer' AND deleted_at IS NULL AND verified=1",'Pending payments'=>"SELECT COUNT(*) AS n FROM payment_requests WHERE status='pending'"] as $label=>$sql):?><div class="panel"><div class="metric"><?=h(one($sql)['n'])?></div><?=h($label)?></div><?php endforeach;?></div>
<div class="panel"><h2>Latest logins</h2><div class="scroll"><table><thead><tr><th>Customer</th><th>Last login</th><th>Platform</th><th>Version</th></tr></thead><tbody><?php foreach(all("SELECT name,email,last_login,platform,app_version FROM users WHERE role='customer' AND deleted_at IS NULL AND last_login IS NOT NULL ORDER BY last_login DESC LIMIT 20") as $u):?><tr><td><?=h($u['name'])?><br><small><?=h($u['email'])?></small></td><td><?=stamp($u['last_login'])?></td><td><?=h($u['platform'])?></td><td><?=h($u['app_version'])?></td></tr><?php endforeach;?></tbody></table></div></div>
<?php elseif($page==='customers'):?>
<div class="panel"><h2>Create customer account</h2><p class="muted">Choose a separate JAPZ password, not the customer's Gmail password. No SMTP required for an independently verified account.</p><?php form_start('master_create_customer');field('name','Customer name');field('email','Gmail / email address','email');field('password','JAPZ password (12–72 bytes)','password');field('password_confirm','Confirm JAPZ password','password');?><label><input class="check" type="checkbox" name="confirm" value="VERIFIED" required> I independently verified the customer's identity and email ownership.</label><?php button('Create active customer');echo '</form>';?></div>
<div class="panel"><h1>Customer management</h1><form method="get"><input type="hidden" name="page" value="customers"><?php field('q','Search name or email','text',(string)($_GET['q']??''),false);button('Search');?></form><div class="scroll"><table><thead><tr><th>Customer</th><th>Account</th><th>Registered / last login</th><th>Membership</th><th>Actions</th></tr></thead><tbody>
<?php $q='%'.substr((string)($_GET['q']??''),0,100).'%';foreach(all("SELECT u.*,p.name AS plan FROM users u LEFT JOIN plans p ON u.plan_id=p.id WHERE u.role='customer' AND u.deleted_at IS NULL AND (u.name LIKE ? OR u.email LIKE ?) ORDER BY u.id DESC LIMIT 200",[$q,$q]) as $u):?><tr><td><?=h($u['name'])?><br><?=h($u['email'])?></td><td><?= $u['enabled']?'Enabled':'Disabled' ?><br><?= $u['verified']?'Verified':'Unverified' ?></td><td><?=stamp($u['created_at'])?><br><?=stamp($u['last_login'])?><br><small><?=h($u['platform'])?> <?=h($u['app_version'])?></small></td><td><?=h($u['plan']??'Free')?><br><?=stamp($u['expires_at'])?></td><td><?php form_start('toggle_user');hidden('id',$u['id']);button($u['enabled']?'Disable':'Enable');echo '</form>';form_start('send_customer_reset');hidden('email',$u['email']);button('Send reset email');echo '</form>';?><details><summary>Edit / delete customer</summary><?php form_start('edit_customer');hidden('id',$u['id']);field('name','Display name','text',$u['name']);button('Save name');echo '</form>';form_start('delete_customer');hidden('id',$u['id']);?><p class="muted">Revokes access and removes account identity. Financial records are retained; resolve pending transactions first. Does not erase cameras stored on the customer device.</p><?php field('confirm','Type DELETE to confirm');button('Delete customer');echo '</form>';?></details></td></tr><?php endforeach;?></tbody></table></div></div>
<?php elseif($page==='billing'):?>
<div class="panel hero"><h1>Payments & plans</h1><p>Payments are <strong><?=enabled_payments()?'enabled':'disabled'?></strong>. Free account access is the default.</p><?php form_start('payments_toggle');button(enabled_payments()?'Disable payment requests':'Enable payment requests');echo '</form>';?><small>Manual confirmation only. Verify funds in your actual merchant or bank account. No card details are collected. Country labels are informational; native app access is not enforced by membership.</small></div>
<div class="split"><div class="panel"><h2>Create plan</h2><?php form_start('plan');field('name','Plan name');field('currency','Currency (AED, INR, USD, EUR, GBP)','text','AED');field('amount','Price (decimal)','text','0.00');field('days','Duration in days','number','30');field('country','Country label (ALL or two-letter code)','text','ALL');button('Create plan');echo '</form>';?></div>
<div class="panel"><h2>Plans</h2><?php foreach(all('SELECT * FROM plans ORDER BY id DESC LIMIT 100') as $p):?><p><strong><?=h($p['name'])?></strong> · <?=money($p['amount_minor'],$p['currency'])?> · <?=h($p['days'])?> days · <?=h($p['country'])?> · <?=$p['enabled']?'Active':'Disabled'?></p><?php form_start('toggle_plan');hidden('id',$p['id']);button('Toggle plan');echo '</form>';endforeach;?></div></div>
<div class="panel"><h2>Transaction review</h2><p class="muted">Refund status records an external refund only; this console does not move money or automatically change membership expiry.</p><div class="scroll"><table><thead><tr><th>Customer</th><th>Amount</th><th>Reference</th><th>Status</th><th>Review</th></tr></thead><tbody><?php foreach(all('SELECT r.*,u.email FROM payment_requests r JOIN users u ON u.id=r.user_id ORDER BY r.id DESC LIMIT 200') as $p):?><tr><td><?=h($p['email'])?></td><td><?=money($p['amount_minor'],$p['currency'])?></td><td><?=h($p['reference'])?></td><td><?=h($p['status'])?></td><td><?php if(in_array($p['status'],['pending','refund_requested'],true)){foreach($p['status']==='pending'?['approved'=>'Confirm received','rejected'=>'Reject']:['refunded'=>'Record external refund'] as $k=>$label){form_start('review');hidden('id',$p['id']);hidden('decision',$k);button($label);echo '</form>';}}?></td></tr><?php endforeach;?></tbody></table></div></div>
<?php elseif($page==='mail'):?>
<div class="panel hero"><h1>Email / SMTP integration</h1><p>Host: <?=h($c['smtp']['host']??'Not configured')?> · Port: <?=h($c['smtp']['port']??'—')?></p><p>Sender: <?=h($c['smtp']['from']??'Not configured')?></p><p class="muted">Configure credentials privately on the server. Passwords are never displayed or stored in GitHub.</p><?php form_start('test_mail');button('Send test to my Master email');echo '</form>';?></div><div class="panel"><h2>Delivery history</h2><div class="scroll"><table><tr><th>Recipient</th><th>Type</th><th>Result</th><th>Time</th></tr><?php foreach(all('SELECT * FROM mail_log ORDER BY id DESC LIMIT 100') as $e):?><tr><td><?=h($e['recipient'])?></td><td><?=h($e['kind'])?></td><td><?=$e['success']?'Sent':'Failed'?></td><td><?=stamp($e['created_at'])?></td></tr><?php endforeach;?></table></div></div>
<?php elseif($page==='logs'):?><div class="panel"><h1>Account activity</h1><div class="scroll"><table><tr><th>Time</th><th>Account</th><th>Action</th><th>Detail</th></tr><?php foreach(all('SELECT a.*,u.email FROM audit a LEFT JOIN users u ON a.user_id=u.id ORDER BY a.id DESC LIMIT 200') as $e):?><tr><td><?=stamp($e['created_at'])?></td><td><?=h($e['email'])?></td><td><?=h($e['event'])?></td><td><?=h($e['detail'])?></td></tr><?php endforeach;?></table></div></div>
<?php endif;?>
<?php else:?>
<nav class="nav"><a href="<?=url('customer')?>">My account</a><a href="<?=url('password')?>">Change password</a></nav>
<?php if($page!=='password'):?>
<div class="panel hero"><h1>Welcome, <?=h($me['name'])?></h1><p><?=h($me['email'])?></p><p>Membership: <?=h($me['expires_at']>now()?(one('SELECT name FROM plans WHERE id=?',[$me['plan_id']])['name']??'Premium'):'Free')?></p><small>Expiry: <?=stamp($me['expires_at'])?>. Your cameras remain in the local application.</small></div>
<?php if(enabled_payments()):?><div class="panel"><h2>Membership requests</h2><p>Pay only to the verified merchant. This portal never requests card numbers or bank passwords.</p><?php if(safe_checkout()):?><p><a href="<?=h(safe_checkout())?>" rel="noopener noreferrer" target="_blank">Open merchant checkout</a></p><?php endif;?><p><?=nl2br(h($c['bank_instructions']??''))?></p><?php form_start('payment');?><label>Choose a plan</label><select name="plan_id" required><?php foreach(all('SELECT * FROM plans WHERE enabled=1 AND amount_minor>0 ORDER BY amount_minor') as $p):?><option value="<?=h($p['id'])?>"><?=h($p['name'])?> · <?=money($p['amount_minor'],$p['currency'])?> · <?=h($p['days'])?> days · <?=h($p['country'])?></option><?php endforeach;?></select><?php field('reference','Transaction reference');button('Submit for manual review');echo '</form>';?></div><?php endif;?>
<div class="panel"><h2>My transaction history</h2><?php foreach(all('SELECT * FROM payment_requests WHERE user_id=? ORDER BY id DESC LIMIT 100',[$me['id']]) as $p):?><p><?=money($p['amount_minor'],$p['currency'])?> · <?=h($p['status'])?> · <?=stamp($p['created_at'])?></p><?php if($p['status']==='approved'){form_start('refund');hidden('id',$p['id']);button('Request refund');echo '</form>';}endforeach;?></div>
<?php endif;endif;?>
<?php if($me&&$page==='password'):?><div class="panel auth"><h1>Change password</h1><?php form_start('change_password');field('old_password','Current password','password');field('password','New password (12–72 bytes)','password');button('Save password');echo '</form>';?></div><?php endif;?>
</main><footer>JAPZ TECHNOLOGY · CENTRAL BACKEND PREVIEW · V10</footer></body></html>
