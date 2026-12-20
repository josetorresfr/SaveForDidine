#!/bin/bash
# Aligns an existing realm with .env. Runs once at each `docker compose up`, and is safe to repeat:
# the realm file is only imported on the very first start.
# Needs the initial administrator password; without it, nothing is changed.
set -euo pipefail

REALM=savefordidine
CFG=/tmp/kcadm.config
kcadm() { /opt/keycloak/bin/kcadm.sh "$@" --config "$CFG"; }

if [ -z "${KC_BOOTSTRAP_ADMIN_PASSWORD:-}" ]; then
  echo "[setup] KEYCLOAK_ADMIN_PASSWORD is empty: realm left unchanged"
  exit 0
fi

if ! answer=$(kcadm config credentials --server http://keycloak:8080/auth --realm master \
  --user "$KC_BOOTSTRAP_ADMIN_USERNAME" --password "$KC_BOOTSTRAP_ADMIN_PASSWORD" 2>&1); then
  echo "[setup] administrator sign-in failed: $(echo "$answer" | tail -n 1)" >&2
  echo "[setup] if you deleted the temporary administrator, empty KEYCLOAK_ADMIN_PASSWORD in .env" >&2
  exit 1
fi

# No rules on the choice of a password. "-s passwordPolicy=" would be ignored: the value must be an empty text.
kcadm update "realms/$REALM" -m -b '{"passwordPolicy":""}'
echo "[setup] no password policy"

kcadm update "realms/$REALM" -s loginTheme=savefordidine
echo "[setup] sign-in page aligned"

id=$(kcadm get clients -r "$REALM" -q clientId=savefordidine-web --fields id --format csv --noquotes | head -n 1)
kcadm update "clients/$id" -r "$REALM" \
  -s "secret=$SFD_WEB_CLIENT_SECRET" -s "redirectUris=[\"$SFD_PUBLIC_URL/oauth2/callback\"]"
echo "[setup] website client aligned"

# Client of our API, for the "My account" page: checks a password, changes it, changes a name.
# "manage-users" is the smallest built-in role that allows it, and the only one its tokens can carry.
# Keycloak's administration API only accepts tokens with the scope kc-admin-api.
id=$(kcadm get clients -r "$REALM" -q clientId=savefordidine-account --fields id --format csv --noquotes | head -n 1)
if [ -z "$id" ]; then
  id=$(kcadm create clients -r "$REALM" -i -s clientId=savefordidine-account -s publicClient=false \
    -s 'defaultClientScopes=["basic","kc-admin-api"]' -s 'optionalClientScopes=[]')
fi
kcadm update "clients/$id" -r "$REALM" -s "secret=$SFD_ACCOUNT_CLIENT_SECRET" \
  -s "description=SaveForDidine API, for names and passwords" \
  -s fullScopeAllowed=false -s standardFlowEnabled=false -s implicitFlowEnabled=false \
  -s directAccessGrantsEnabled=true -s serviceAccountsEnabled=true
kcadm add-roles -r "$REALM" --uusername service-account-savefordidine-account \
  --cclientid realm-management --rolename manage-users
management=$(kcadm get clients -r "$REALM" -q clientId=realm-management --fields id --format csv --noquotes | head -n 1)
role=$(kcadm get "clients/$management/roles/manage-users" -r "$REALM" --fields id,name)
kcadm create "clients/$id/scope-mappings/clients/$management" -r "$REALM" -b "[$role]"
echo "[setup] account client aligned"

# Last step: it changes the issuer of the master realm, so the session above stops working.
# Administrators then sign in on the local address, never on the public one.
kcadm update realms/master -s "attributes.frontendUrl=$KC_HOSTNAME_ADMIN"
echo "[setup] administration kept on $KC_HOSTNAME_ADMIN"
