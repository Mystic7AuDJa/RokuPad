RokuPad release signing key (created 2026-12-01)
  rokupad-release.p12   PKCS12 keystore, alias "rokupad", RSA 3072, valid 50 years
  keystore.properties   store/key passwords used by the build scripts

Keep both files private and backed up. Every RokuPad update must be signed
with this key, otherwise Android refuses to install it over the installed app.
Anyone holding this key can sign an app that installs as a RokuPad update, so
never publish it.
