<?php
declare(strict_types=1);
if(PHP_SAPI!=='cli'){http_response_code(404);exit;}
require dirname(__DIR__).'/src/bootstrap.php';
try {
    if(one("SELECT id FROM users WHERE role='master'"))throw new RuntimeException('Primary Master already exists.');
    echo "Master email: ";$email=trim((string)fgets(STDIN));
    echo "Master name: ";$name=trim((string)fgets(STDIN));
    $password=getenv('JAPZ_MASTER_PASSWORD');
    if($password===false||$password==='')throw new RuntimeException('Set JAPZ_MASTER_PASSWORD securely in your shell environment first (see deployment guide).');
    $id=create_user($name,$email,$password,'master');audit($id,'Master initialized');
    echo "Primary Master created. Use the /index.php?page=master login.\n";
}catch(Throwable $e){fwrite(STDERR,$e->getMessage()."\n");exit(1);}
