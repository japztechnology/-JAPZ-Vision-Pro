<?php
declare(strict_types=1);
$dir=sys_get_temp_dir().'/japz-test-'.bin2hex(random_bytes(8));mkdir($dir,0700);
$config=['environment'=>'development','base_url'=>'http://localhost:8080','database'=>$dir.'/test.sqlite','require_email_verification'=>false,'smtp'=>[],'checkout_url'=>'','bank_instructions'=>''];
file_put_contents($dir.'/config.php','<?php return '.var_export($config,true).';');putenv('JAPZ_CONFIG='.$dir.'/config.php');
require dirname(__DIR__).'/src/bootstrap.php';
function check(bool $ok,string $message):void {if(!$ok)throw new RuntimeException($message);echo "PASS: $message\n";}
function rejects(callable $f,string $message):void {try{$f();}catch(Throwable $e){check(true,$message);return;}throw new RuntimeException($message.' failed');}
try{
    $master=create_user('Owner','owner@example.test','example-Master-123','master');
    rejects(fn()=>create_user('Other','other@example.test','example-Master-123','master'),'Only one primary Master');
    rejects(fn()=>query('UPDATE users SET enabled=0 WHERE id=?',[$master]),'Master cannot be disabled');
    rejects(fn()=>query('DELETE FROM users WHERE id=?',[$master]),'Master cannot be deleted');
    $direct=master_create_customer($master,'Direct customer','direct@example.test','direct-test-password-123','direct-test-password-123',true);
    check(user($direct)['verified']===1&&user($direct)['enabled']===1,'Master-created customer is active');
    check(authenticate('direct@example.test','direct-test-password-123','android','11.9')['id']===$direct,'Master-created customer can use Android API credentials');
    rejects(fn()=>master_create_customer($direct,'Other','other@example.test','direct-test-password-123','direct-test-password-123',true),'Customer cannot create another customer');
    rejects(fn()=>master_create_customer($master,'Duplicate','direct@example.test','another-test-password-123','another-test-password-123',true),'Duplicate email rejected');
    rejects(fn()=>master_create_customer($master,'Unverified','unverified@example.test','direct-test-password-123','direct-test-password-123',false),'Identity confirmation required');
    rejects(fn()=>master_create_customer($master,'Mismatch','mismatch@example.test','direct-test-password-123','different-test-password-123',true),'Matching password required');
    check(authenticate('direct@example.test','direct-test-password-123')['id']===$direct,'Original password unchanged after duplicate attempt');
    $customer=register_customer('Test customer','customer@example.test','example-Customer-123');
    $u=authenticate('customer@example.test','example-Customer-123','android','10.0');
    check($u['role']==='customer'&&$u['platform']==='android'&&$u['app_version']==='10.0','Customer login records platform/version');
    check(!array_key_exists('password_hash',public_user($u)),'Password hash excluded from API');
    rejects(fn()=>authenticate('customer@example.test','wrong-password'),'Incorrect password rejected');
    $token=issue_token($u,'api',3600);check(token_user($token,'api')['id']===$customer,'API token valid');
    query('UPDATE users SET enabled=0,auth_epoch=auth_epoch+1 WHERE id=?',[$customer]);check(token_user($token,'api')===null,'Disabled customer cannot use API session');
    query('UPDATE users SET enabled=1 WHERE id=?',[$customer]);check(token_user($token,'api')===null,'Old token remains revoked after re-enable');
    $u=user($customer);$reset=issue_token($u,'reset',3600);check(token_user($reset,'api')===null,'Reset token cannot authorize API');check(token_user($reset,'reset',true)!==null&&token_user($reset,'reset')===null,'One-time token consumed');
    check(!enabled_payments(),'Payments off by default');
    rejects(fn()=>create_payment($u,1,'REFERENCE'),'Payment submission blocked by default');
    query("INSERT INTO plans(name,currency,amount_minor,days) VALUES('Premium','AED',1000,30)");
    query("UPDATE settings SET value='1' WHERE key='payments_enabled'");
    $payment=create_payment($u,1,'TEST-REFERENCE');
    review_payment($payment,'approved',$master);check(user($customer)['expires_at']>now(),'Manual confirmation activates membership');
    rejects(fn()=>review_payment($payment,'approved',$master),'Payment cannot be confirmed twice');
    $duplicate=create_payment($u,1,'TEST-REFERENCE');rejects(fn()=>review_payment($duplicate,'approved',$master),'Duplicate reference cannot be confirmed');
    $other=register_customer('Other customer','second@example.test','example-Customer-456');rejects(fn()=>request_refund(user($other),$payment),'Other customer cannot request refund');
    request_refund(user($customer),$payment);review_payment($payment,'refunded',$master);check(one('SELECT status FROM payment_requests WHERE id=?',[$payment])['status']==='refunded','Manual external refund recorded');
    edit_customer($customer,'Updated customer',$master);check(user($customer)['name']==='Updated customer','Master edits customer');
    rejects(fn()=>edit_customer($customer,'Invalid',$other),'Customer cannot edit another customer');
    rejects(fn()=>delete_customer($master,$master),'Master cannot delete Primary Master');
    rejects(fn()=>delete_customer($customer,$master),'Pending payment blocks deletion');
    review_payment($duplicate,'rejected',$master);
    $oldToken=issue_token(user($customer),'api',3600);delete_customer($customer,$master);
    check(user($customer)['deleted_at']!==null&&token_user($oldToken,'api')===null&&by_email('customer@example.test')===null,'Deleted customer identity and session revoked');
    check(one('SELECT status FROM payment_requests WHERE id=?',[$payment])['status']==='refunded','Financial history retained');
    echo "All backend smoke tests passed.\n";
}finally{foreach(glob($dir.'/*') as $f)@unlink($f);@rmdir($dir);}
