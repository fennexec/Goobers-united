
#!/usr/bin/env bash

set -euo pipefail

# Configuration
TARGET_DIR="claude-project"

# Find repository root
REPO_ROOT="$(git rev-parse --show-toplevel)"
cd "$REPO_ROOT"

# Check for unrelated staged changes
while IFS= read -r file; do
  case "$file" in
    "$TARGET_DIR"|"$TARGET_DIR"/*) ;;
    *)
      echo "ERROR: Other files are already staged: $file"
      echo "Commit or unstage those changes first."
      exit 1
      ;;
  esac
done < <(git diff --cached --name-only)

# Stage only the Claude project
git add -- "$TARGET_DIR"

# Check whether anything changed
if git diff --cached --quiet -- "$TARGET_DIR"; then
  echo "No changes to upload."
  exit 0
fi

# Show changes
echo ""
echo "Files ready to upload:"
git diff --cached --stat -- "$TARGET_DIR"

echo ""
read -r -p "Commit and upload to GitHub? (y/n): " answer

if [[ "$answer" != "y" && "$answer" != "Y" ]]; then
  echo "Upload cancelled."
  exit 0
fi

# Commit and push
git commit -m "Update Claude Code project: $(date +%Y-%m-%d)"

BRANCH="$(git branch --show-current)"
git push -u origin "$BRANCH"

echo ""
echo "Successfully uploaded to GitHub!"
