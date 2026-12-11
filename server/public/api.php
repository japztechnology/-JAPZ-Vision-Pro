<?php
declare(strict_types=1);
require dirname(__DIR__).'/src/bootstrap.php';
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');
header('X-Content-Type-Options: nosniff');
function reply(array $data,int $status=200): never {http_response_code($status);echo json_encode($data,JSON_UNESCAPED_SLASHES|JSON_INVALID_UTF8_SUBSTITUTE);exit;}
try {
    $c=config();
    if($c['environment']!=='development' && empty($_SERVER['HTTPS']))reply(['error'=>'HTTPS required'],403);
    $action=(string)($_GET['action']??'');
    if($action==='health'&&$_SERVER['REQUEST_METHOD']==='GET'){db();reply(['service'=>'JAPZ Vision Pro','api_version'=>1]);}
    if($_SERVER['REQUEST_METHOD']!=='POST')reply(['error'=>'POST required'],405);
    $raw=file_get_contents('php://input',false,null,0,16385);
    if(strlen($raw)>16384)reply(['error'=>'Request too large'],413);
    $d=json_decode($raw,true,32,JSON_THROW_ON_ERROR);
    if(!is_array($d))reply(['error'=>'JSON object required'],400);
    $email=(string)($d['email']??'');
    if($action==='register'){register_customer((string)($d['name']??''),$email,(string)($d['password']??''));reply(['message'=>'Account created. Verify your email if required.'],201);}
    if($action==='verify-request'||$action==='reset-request'){request_link($email,$action==='verify-request'?'verify':'reset');reply(['message'=>'If eligible, an email will be sent.']);}
    if($action==='login'){
        $u=authenticate($email,(string)($d['password']??''),(string)($d['platform']??'other'),(string)($d['version']??''));
        if($u['role']!=='customer')reply(['error'=>'Use the Master web console.'],403);
        reply(['token'=>issue_token($u,'api',86400),'expires_in'=>86400,'user'=>public_user($u)]);
    }
    $auth=$_SERVER['HTTP_AUTHORIZATION']??'';
    if(!preg_match('/^Bearer ([a-f0-9]{64})$/D',$auth,$m))reply(['error'=>'Authentication required'],401);
    $u=token_user($m[1],'api');
    if(!$u||$u['role']!=='customer')reply(['error'=>'Session expired or account unavailable'],401);
    if($action==='me')reply(['user'=>public_user($u),'membership_active'=>!empty($u['expires_at'])&&$u['expires_at']>now(),'payments_enabled'=>enabled_payments()]);
    if($action==='logout'){query('DELETE FROM tokens WHERE hash=?',[hash('sha256',$m[1])]);reply(['ok'=>true]);}
    if($action==='plans')reply(['payments_enabled'=>enabled_payments(),'plans'=>all('SELECT * FROM plans WHERE enabled=1 ORDER BY currency,amount_minor'),'checkout_url'=>enabled_payments()?safe_checkout():'','bank_instructions'=>enabled_payments()?(string)($c['bank_instructions']??''):'']);
    if($action==='payment-request'){reply(['id'=>create_payment($u,(int)($d['plan_id']??0),(string)($d['reference']??''))],201);}
    if($action==='payments')reply(['payments'=>all('SELECT p.*,l.name AS plan FROM payment_requests p JOIN plans l ON p.plan_id=l.id WHERE p.user_id=? ORDER BY p.id DESC LIMIT 100',[$u['id']])]);
    if($action==='refund-request'){request_refund($u,(int)($d['id']??0));reply(['ok'=>true]);}
    reply(['error'=>'Unknown operation'],404);
}catch(JsonException $e){reply(['error'=>'Invalid JSON'],400);}
catch(DomainException $e){reply(['error'=>$e->getMessage()],400);}
catch(Throwable $e){error_log('JAPZ API failure: '.get_class($e));reply(['error'=>'Service unavailable'],503);}
