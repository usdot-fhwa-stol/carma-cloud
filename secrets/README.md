# Secrets

Files in this folder are ignored by git, except this README. Put deployment secrets here.

* `cc_admin_password`: the CARMA Cloud admin password. `docker compose` mounts it as the `cc_admin_password` secret. Set `CC_ADMIN_SECRET_FILE` to use a file somewhere else.

Create it so only you can read it, for example:

```
(umask 077; read -s -p "CARMA Cloud admin password: " PW && echo && printf '%s' "$PW" > secrets/cc_admin_password)
```
