<?php
// Copy to config.local.php OUTSIDE the public web root. Never commit real values.
return [
    'environment' => 'production',
    'base_url' => 'https://vision.example.com',
    'database' => __DIR__ . '/var/vision.sqlite',
    'require_email_verification' => true,
    'smtp' => [
        'host' => 'smtp.gmail.com', 'port' => 587, 'encryption' => 'tls',
        'username' => '', 'password' => '', 'from' => '', 'name' => 'JAPZ Vision Pro',
    ],
    // Use only your own verified merchant's hosted checkout page. Manual confirmation only.
    'checkout_url' => '',
    'bank_instructions' => '',
];
