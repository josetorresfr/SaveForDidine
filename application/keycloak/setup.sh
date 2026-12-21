#!/bin/bash
# Aligns an existing realm with .env. Runs once at each `docker compose up`, and is safe to repeat:
# the realm file is only imported on the very first start.
# Needs the initial administrator password; without it, nothing is changed.
set -euo pipefail

REALM=savefordidine
CFG=/tmp/kcadm.config
ERR=/tmp/kcadm.err

sign_in() {
  /opt/keycloak/bin/kcadm.sh config credentials --config "$CFG" --server http://keycloak:8080/auth --realm master \
    --user "$KC_BOOTSTRAP_ADMIN_USERNAME" --password "$KC_BOOTSTRAP_ADMIN_PASSWORD"
}

# kcadm keeps its 60-second token until it has expired here. On a loaded server, just after Keycloak starts, a
# call sent just before that can arrive after it and get "HTTP 401": sign in again and repeat that call, once.
# A call refused with 401 changed nothing, so repeating it is safe.
kcadm() {
  if /opt/keycloak/bin/kcadm.sh "$@" --config "$CFG" 2>"$ERR"; then return 0; fi
  if grep -q 'HTTP 401' "$ERR"; then
    echo "[setup] HTTP 401: signing in again" >&2
    sign_in >/dev/null 2>"$ERR" && /opt/keycloak/bin/kcadm.sh "$@" --config "$CFG" 2>"$ERR" && return 0
  fi
  cat "$ERR" >&2
  return 1
}

if [ -z "${KC_BOOTSTRAP_ADMIN_PASSWORD:-}" ]; then
  echo "[setup] KEYCLOAK_ADMIN_PASSWORD is empty: realm left unchanged"
  exit 0
fi

if ! answer=$(sign_in 2>&1); then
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

# Search by an AI assistant (design section 5), only when the administrator turns it on (AI-3).
# The scope mcp:search adds the MCP address as the only audience: these tokens open nothing else, and the
# tokens of the website and the phone do not open the search. Didine is asked to consent (AI-4).
id=$(kcadm get clients -r "$REALM" -q clientId=savefordidine-ai --fields id --format csv --noquotes | head -n 1)
if [ "${SFD_MCP_ENABLED:-false}" != "true" ]; then
  if [ -n "$id" ]; then kcadm update "clients/$id" -r "$REALM" -s enabled=false; fi
  echo "[setup] AI assistants: off"
else
  scope=$(kcadm get client-scopes -r "$REALM" --fields id,name --format csv --noquotes | grep ',mcp:search$' | cut -d, -f1 || true)
  if [ -z "$scope" ]; then
    scope=$(kcadm create client-scopes -r "$REALM" -i -s name=mcp:search -s protocol=openid-connect)
  fi
  kcadm update "client-scopes/$scope" -r "$REALM" -s "description=Search in SaveForDidine" \
    -s 'attributes."display.on.consent.screen"=true' -s 'attributes."include.in.token.scope"=true' \
    -s 'attributes."consent.screen.text"=${mcpSearchConsent}'
  # Rewritten each time, so that it follows PUBLIC_URL
  for old in $(kcadm get "client-scopes/$scope/protocol-mappers/models" -r "$REALM" --fields id --format csv --noquotes); do
    kcadm delete "client-scopes/$scope/protocol-mappers/models/$old" -r "$REALM"
  done
  kcadm create "client-scopes/$scope/protocol-mappers/models" -r "$REALM" -b '{"name": "audience mcp",
    "protocol": "openid-connect", "protocolMapper": "oidc-audience-mapper", "config": {
    "included.custom.audience": "'"$SFD_PUBLIC_URL"'/mcp", "access.token.claim": "true",
    "id.token.claim": "false", "introspection.token.claim": "true"}}'

  redirects=$(printf '"%s",' ${SFD_AI_REDIRECT_URIS:-})
  if [ -z "$id" ]; then
    id=$(kcadm create clients -r "$REALM" -i -s clientId=savefordidine-ai \
      -s 'defaultClientScopes=["basic"]' -s 'optionalClientScopes=["mcp:search","offline_access"]')
  fi
  kcadm update "clients/$id" -r "$REALM" -s enabled=true -s 'name=${aiClientName}' \
    -s "description=AI assistants, for searching with MCP" -s publicClient=true -s consentRequired=true \
    -s fullScopeAllowed=false -s standardFlowEnabled=true -s implicitFlowEnabled=false \
    -s directAccessGrantsEnabled=false -s serviceAccountsEnabled=false -s 'webOrigins=[]' \
    -s 'attributes."pkce.code.challenge.method"=S256' -s "redirectUris=[${redirects%,}]"
  # Assistants ask for offline_access, so that Didine does not sign in again each day; an administrator
  # revokes it in Keycloak, under Users, Sessions
  offline=$(kcadm get client-scopes -r "$REALM" --fields id,name --format csv --noquotes | grep ',offline_access$' | cut -d, -f1)
  for optional in "$scope" "$offline"; do
    kcadm update "clients/$id/optional-client-scopes/$optional" -r "$REALM"
  done
  echo "[setup] AI assistants: on, for ${SFD_AI_REDIRECT_URIS:-no address}"
fi

# Last step: it changes the issuer of the master realm, so the session above stops working.
# Administrators then sign in on the local address, never on the public one.
kcadm update realms/master -s "attributes.frontendUrl=$KC_HOSTNAME_ADMIN"
echo "[setup] administration kept on $KC_HOSTNAME_ADMIN"
