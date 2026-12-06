#!/bin/sh
# Met à jour les digests des images dans gitops/prod/kustomization.yaml avec ceux d'une livraison du CD.
# Usage : scripts/update-digests.sh [ID_DU_RUN]   (sans argument : dernier run CD réussi sur main)
# Prérequis : gh (connecté). Ensuite : commit + pull request ; Argo CD déploie après la fusion.
set -eu

cd "$(dirname "$0")/.."
KUSTOMIZATION=gitops/prod/kustomization.yaml

RUN=${1:-$(gh run list --workflow CD --branch main --status success --limit 1 --json databaseId --jq '.[0].databaseId')}
[ -n "$RUN" ] || { echo "Aucun run CD réussi trouvé." >&2; exit 1; }

DIR=$(mktemp -d)
trap 'rm -rf "$DIR"' EXIT
gh run download "$RUN" --pattern 'deploiement-*' -D "$DIR"
IMAGES=$(find "$DIR" -name kustomize-images.yaml | head -1)
[ -n "$IMAGES" ] || { echo "Le run $RUN n'a pas produit de manifeste de déploiement." >&2; exit 1; }

# On retire l'ancien bloc « images » (jusqu'à la fin du fichier) puis on ajoute le nouveau.
sed -i.bak '/^images:/,$d' "$KUSTOMIZATION" && rm -f "$KUSTOMIZATION.bak"
cat "$IMAGES" >> "$KUSTOMIZATION"

echo "Digests du run $RUN écrits dans $KUSTOMIZATION :"
sed -n '/^images:/,$p' "$KUSTOMIZATION"
