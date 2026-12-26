#!/usr/bin/env bash
# Run once in the Google Cloud Shell: lets this repository's build upload to Google Play, without a key.
# GitHub proves with every run which repository, branch and workflow is asking. Google accepts only
# android.yml on main of P.Lumen-PL, so pull requests and other branches get nothing.
# What the account may do is set in the Play Console (Users and permissions). It can be run again.
set -euo pipefail

REPO_ID=1504570957   # otabbakha/P.Lumen-PL; the number stays the same when the repository is renamed
CONDITION="assertion.repository_id == '$REPO_ID' && assertion.ref == 'refs/heads/main' && assertion.workflow_ref.endsWith('/.github/workflows/android.yml@refs/heads/main') && assertion.event_name in ['push', 'workflow_dispatch']"

PROJECT=$(gcloud projects list --filter="projectId:plumen-play-* AND lifecycleState:ACTIVE" --format="value(projectId)" --limit=1)
if [ -z "$PROJECT" ]; then
  PROJECT="plumen-play-$(od -An -N4 -tx1 /dev/urandom | tr -d ' \n')"
  gcloud projects create "$PROJECT" --name="P.Lumen Play"
fi
NUMBER=$(gcloud projects describe "$PROJECT" --format="value(projectNumber)")
ACCOUNT="play-upload@$PROJECT.iam.gserviceaccount.com"
POOL="projects/$NUMBER/locations/global/workloadIdentityPools/github"
g() { gcloud --quiet --project="$PROJECT" "$@"; }

g services enable androidpublisher.googleapis.com iam.googleapis.com iamcredentials.googleapis.com sts.googleapis.com

g iam service-accounts describe "$ACCOUNT" >/dev/null 2>&1 ||
  g iam service-accounts create play-upload --display-name="P.Lumen upload to Google Play"
g iam workload-identity-pools describe github --location=global >/dev/null 2>&1 ||
  g iam workload-identity-pools create github --location=global --display-name="GitHub"
if g iam workload-identity-pools providers describe p-lumen --location=global --workload-identity-pool=github >/dev/null 2>&1; then
  DO=update-oidc
else
  DO=create-oidc
fi
g iam workload-identity-pools providers "$DO" p-lumen --location=global --workload-identity-pool=github \
  --issuer-uri="https://token.actions.githubusercontent.com" \
  --attribute-mapping="google.subject=assertion.sub,attribute.repository_id=assertion.repository_id" \
  --attribute-condition="$CONDITION"

# A new account is not known everywhere at once.
for try in 1 2 3 4 5 6; do
  g iam service-accounts add-iam-policy-binding "$ACCOUNT" --role=roles/iam.workloadIdentityUser \
    --member="principalSet://iam.googleapis.com/$POOL/attribute.repository_id/$REPO_ID" >/dev/null && break
  [ "$try" = 6 ] && exit 1
  sleep 10
done

cat <<END

Done. Neither line is a secret.

1) Play Console, Users and permissions, invite this address:
$ACCOUNT

2) GitHub, variable PLAY_ACCESS:
$POOL/providers/p-lumen,$ACCOUNT
END
