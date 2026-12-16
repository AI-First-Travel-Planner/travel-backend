#!/usr/bin/env bash
# Kiểm dấu vết ghi công AI. Đọc BRANCH, TITLE, BODY, BASE_SHA, HEAD_SHA từ môi trường.
# Chạy tay: BRANCH=... TITLE=... BODY=... BASE_SHA=origin/main HEAD_SHA=HEAD bash .github/scripts/no-ai-trace.sh
set -euo pipefail

pattern='co-authored-by:[^\n]*(claude|anthropic|copilot|chatgpt|openai|gemini|cursor|codex)|generated (with|by) \[?(claude|chatgpt|copilot|cursor|codex)|claude-session|claude-projects-attribution|noreply@anthropic\.com|🤖'
failed=0

report() {
  echo "::error::$1"
  failed=1
}

if printf '%s' "${BRANCH:-}" | grep -qiE 'claude|chatgpt|copilot|codex'; then
  report "Tên nhánh có tên công cụ AI: ${BRANCH}"
fi

if printf '%s' "${TITLE:-}" | grep -qiE "$pattern"; then
  report "Tiêu đề PR có dấu vết AI"
fi

if printf '%s' "${BODY:-}" | grep -qiE "$pattern"; then
  report "Thân PR có dấu vết AI:"
  printf '%s\n' "${BODY:-}" | grep -niE "$pattern" | head -5
fi

if [ -n "${BASE_SHA:-}" ] && [ -n "${HEAD_SHA:-}" ]; then
  while read -r sha; do
    [ -z "$sha" ] && continue
    if git log -1 --format=%B "$sha" | grep -qiE "$pattern"; then
      report "Commit $(git log -1 --format='%h %s' "$sha") có dấu vết AI"
      git log -1 --format=%B "$sha" | grep -niE "$pattern" | head -5
    fi
  done < <(git rev-list "${BASE_SHA}..${HEAD_SHA}")
fi

if [ "$failed" -ne 0 ]; then
  echo "Xoá các dòng trên (sửa thân PR, hoặc viết lại message commit) rồi đẩy lại. Rule: .claude/rules/10-no-ai-attribution.md"
  exit 1
fi
echo "Không thấy dấu vết AI."
