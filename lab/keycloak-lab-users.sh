#!/usr/bin/env bash
# Runs inside the Keycloak container (lab/lab.sh pipes it there). Adds the
# lab's realm role, client and user to an existing finflow realm.
# keycloak/finflow-realm.json declares them too, but --import-realm skips a
# realm that already exists, so a stack created before the lab lacks them.
# Idempotent: existing entries are left as they are.
set -euo pipefail

kcadm=/opt/keycloak/bin/kcadm.sh
realm=finflow

for _ in $(seq 1 60); do
  if "$kcadm" config credentials --server http://localhost:8080 --realm master \
      --user "$KC_BOOTSTRAP_ADMIN_USERNAME" --password "$KC_BOOTSTRAP_ADMIN_PASSWORD" >/dev/null 2>&1; then
    break
  fi
  sleep 2
done

if ! "$kcadm" get roles/LAB_ADMIN -r "$realm" >/dev/null 2>&1; then
  "$kcadm" create roles -r "$realm" -s name=LAB_ADMIN \
    -s 'description=Switches failure-lab breakpoints (lab profile only)'
  echo "Keycloak: created role LAB_ADMIN"
fi

if ! "$kcadm" get clients -r "$realm" -q clientId=finflow-lab --fields clientId | grep -q finflow-lab; then
  "$kcadm" create clients -r "$realm" -s clientId=finflow-lab -s 'name=FinFlow Lab Console' -s enabled=true \
    -s publicClient=true -s standardFlowEnabled=false -s directAccessGrantsEnabled=true >/dev/null
  echo "Keycloak: created client finflow-lab"
fi

if ! "$kcadm" get users -r "$realm" -q username=lab-admin -q exact=true --fields username | grep -q lab-admin; then
  "$kcadm" create users -r "$realm" -s username=lab-admin -s enabled=true -s emailVerified=true \
    -s email=lab-admin@example.com -s firstName=Lab -s lastName=Admin >/dev/null
  "$kcadm" set-password -r "$realm" --username lab-admin --new-password lab-admin
  echo "Keycloak: created user lab-admin"
fi
# Also for a lab-admin created before it needed ADMIN (manual adjustments, case 6).
"$kcadm" add-roles -r "$realm" --uusername lab-admin --rolename USER --rolename ADMIN --rolename LAB_ADMIN
