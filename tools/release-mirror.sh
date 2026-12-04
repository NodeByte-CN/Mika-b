#!/usr/bin/env bash
# ============================================================================
# Mika-b 上游更新包镜像 + 自动发行（tag + Release）
# 由 .github/workflows/sync-upstream.yml 每日调度；也可本地手动执行（DRY_RUN=1 演练）。
#
# 更新包来源（全部 GET）：上游 wangzan101/Mika 的最新正式 Release 资产（APK）。
# 已在 fork 上发行过（tag 为 v<x.y.z> 的 Release 存在）则视为已归档，不重复下载。
# 下载/上传失败最多重试 3 次；仍失败保留本地文件并在汇报写明失败环节。
# 一次跨多个版本时只发行最新那个，并汇报被跳过的版本号。
# ============================================================================
set -euo pipefail

UPSTREAM_REPO="${UPSTREAM_REPO:-wangzan101/Mika}"
FORK_REPO="${FORK_REPO:-NodeByte-CN/Mika-b}"
APP_ID="${APP_ID:-com.wangzan101.mika}"
MAX_RETRY="${MAX_RETRY:-3}"
DRY_RUN="${DRY_RUN:-0}"
SKIP_DOWNLOAD="${SKIP_DOWNLOAD:-0}"

WORKDIR="${WORKDIR:-$PWD}"
mkdir -p "$WORKDIR"
cd "$WORKDIR"
FETCH_TIME="$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
SUMMARY="${GITHUB_STEP_SUMMARY:-}"

say()   { printf '%s\n' "$*"; }
die()   { printf '【失败环节】%s\n' "$*" >&2; exit 1; }
note()  { printf '%s\n' "$*" >> "$SUMMARY" 2>/dev/null || true; }
mb_of() { awk -v b="$1" 'BEGIN{printf "%.1f", b/1048576}'; }

fetch_get() { # $1=url  $2=输出文件  $3=单次超秒(可选)
  local url="$1" out="$2" tmo="${3:-120}" i rc
  for ((i = 1; i <= MAX_RETRY; i++)); do
    curl -fsSL --max-time "$tmo" -D "${out}.headers" -o "$out" "$url" && return 0
    rc=$?
    say "GET 失败（curl rc=$rc，第 $i/$MAX_RETRY 次）：$url"
    [ "$i" -lt "$MAX_RETRY" ] && sleep $((i * 5))
  done
  return 1
}

header_value() { # $1=头文件  $2=头名称(不区分大小写)
  [ -f "$1" ] || return 0
  tr -d '\r' < "$1" | awk -v h="$(printf '%s' "$2" | tr 'A-Z' 'a-z')" '
    BEGIN{IGNORECASE=1} {line=$0; sub(/:.*/,"",line); gsub(/[ \t]/,"",line);
    if(tolower(line)==h){sub(/^[^:]*:[ \t]*/,""); print; exit}}'
}

gh_code() { # $1=METHOD $2=path $3=输出文件 $4=JSON数据(可选) → 打印 HTTP 状态码
  local method="$1" path="$2" out="$3" data="${4:-}" code
  if [ -n "$data" ]; then
    code=$(curl -sS -o "$out" -w '%{http_code}' -X "$method" \
      -H "Authorization: Bearer ${GH_TOKEN:-}" \
      -H "Accept: application/vnd.github+json" \
      -H "X-GitHub-Api-Version: 2022-11-28" \
      -H "Content-Type: application/json" -d "$data" "https://api.github.com$path")
  else
    code=$(curl -sS -o "$out" -w '%{http_code}' -X "$method" \
      -H "Authorization: Bearer ${GH_TOKEN:-}" \
      -H "Accept: application/vnd.github+json" \
      -H "X-GitHub-Api-Version: 2022-11-28" "https://api.github.com$path")
  fi
  printf '%s' "$code"
}

# ============================================================================
# 1) 上游最新正式 Release（GET）
# ============================================================================
code=$(gh_code GET "/repos/${UPSTREAM_REPO}/releases/latest" up_latest.json)
[ "$code" = 200 ] || die "上游最新 Release 获取失败（HTTP $code，已重试 ${MAX_RETRY} 次）"

TAG=$(jq -r '.tag_name // empty' up_latest.json)
VER="${TAG#v}"
UP_NAME=$(jq -r '.name // empty' up_latest.json)
UP_BODY=$(jq -r '.body // empty' up_latest.json)
[ -n "$TAG" ] || die "上游 Release 缺少 tag_name"
say "上游最新版本：${TAG}（${UP_NAME:--}）"

# ============================================================================
# 2) 是否已归档（fork 上已有该 tag 的 Release）
# ============================================================================
code=$(gh_code GET "/repos/${FORK_REPO}/releases/tags/${TAG}" fork_rel.json)
if [ "$code" = 200 ]; then
  LINE="无更新（当前 ${TAG}）"
  say "$LINE"; note "$LINE"
  exit 0
fi

# ============================================================================
# 3) 下载上游 APK 资产（最多重试 3 次，校验体积）
# ============================================================================
jq -r '.assets[]? | select(.name | endswith(".apk")) | [.name, .browser_download_url, (.size|tostring)] | @tsv' \
  up_latest.json > apk_assets.tsv
[ -s apk_assets.tsv ] || die "上游 Release ${TAG} 未包含 APK 资产"

APK_LIST=()
while IFS=$'\t' read -r name url size; do
  [ -n "$name" ] || continue
  if [ "$SKIP_DOWNLOAD" = 1 ]; then
    APK_LIST+=("${name}|${size}|(未下载)|(SKIP_DOWNLOAD)|${url}")
    continue
  fi
  say "开始下载 ${name}（期望体积 ${size} 字节）..."
  fetch_get "$url" "$name" 1800 || die "APK 下载失败：$name（已重试 ${MAX_RETRY} 次），本地保留已下载内容"
  actual=$(stat -c '%s' "$name")
  if [ -n "$size" ] && [ "$actual" != "$size" ]; then
    die "校验失败：${name} 体积不一致（期望 ${size}，实得 ${actual}）——已停止上传"
  fi
  sha=$(sha256sum "$name" | awk '{print $1}')
  lm=$(header_value "${name}.headers" "Last-Modified")
  APK_LIST+=("${name}|${actual}|${sha}|${lm}|${url}")
  say "  体积 ${actual} 字节（约 $(mb_of "$actual") MB），SHA-256 ${sha}"
done < apk_assets.tsv

# ============================================================================
# 4) 被跳过的版本（fork 最新 tag 之后、当前版本之前）
# ============================================================================
FORK_LAST_TAG=""
gh_code GET "/repos/${FORK_REPO}/tags?per_page=100" fork_tags.json >/dev/null || true
FORK_LAST_TAG=$(jq -r '[.[]?.name | select(test("^v[0-9]+(\\.[0-9]+)+$"))] | if length==0 then "" else (max_by(sub("^v";"")|split(".")|map(tonumber? // 0))) end' fork_tags.json 2>/dev/null || echo "")
gh_code GET "/repos/${UPSTREAM_REPO}/releases?per_page=100" up_releases.json >/dev/null || true
SKIPPED=$(jq -r --arg last "$FORK_LAST_TAG" --arg cur "$TAG" '
  def key(t): (t | sub("^v";"") | split(".") | map(tonumber? // 0));
  [.[]?.tag_name | select(test("^v[0-9]+(\\.[0-9]+)+$"))] | unique
  | map(select((key(.) < key($cur)) and (($last == "") or (key(.) > key($last)))))
  | if length > 15 then (.[0:15] | join(", ")) + " 等 \(length) 个" else join(", ") end' up_releases.json 2>/dev/null || true)
[ -n "$SKIPPED" ] || SKIPPED="无"

# ============================================================================
# 5) manifest.txt
# ============================================================================
TOTAL_SIZE=$(printf '%s\n' "${APK_LIST[@]}" | awk -F'|' '{s+=$2} END{print s+0}')
{
  printf 'Mika-b 归档清单（上游 %s 镜像发行）\n' "$UPSTREAM_REPO"
  printf '==================================\n'
  printf '版本: %s\n' "$VER"
  printf 'tag: %s\n' "$TAG"
  printf '包名(Android applicationId): %s\n' "$APP_ID"
  printf '总体积: %s 字节（约 %s MB）\n' "$TOTAL_SIZE" "$(mb_of "$TOTAL_SIZE")"
  printf '抓取时间: %s\n' "$FETCH_TIME"
  printf '被跳过的版本（只归档最新）: %s\n' "$SKIPPED"
  printf '\n安装包明细：\n'
  for item in "${APK_LIST[@]}"; do
    IFS='|' read -r n sz sha lm url <<< "$item"
    printf -- '- %s\n    体积: %s 字节（约 %s MB）\n    SHA-256: %s\n    上游地址: %s\n    服务器 Last-Modified: %s\n' \
      "$n" "$sz" "$(mb_of "${sz:-0}")" "$sha" "$url" "${lm:-未知}"
  done
} > manifest.txt
say "---- manifest.txt ----"; cat manifest.txt; say "----------------------"

# ============================================================================
# 6) Release 说明
# ============================================================================
REL_TITLE="${UP_NAME:-Mika ${TAG}}（自动镜像发行）"
{
  printf 'Mika %s 自动镜像发行（来源：上游 %s 官方 Release，全部 GET）\n\n' "$VER" "$UPSTREAM_REPO"
  printf -- '- 总体积：%s 字节（约 %s MB）\n' "$TOTAL_SIZE" "$(mb_of "$TOTAL_SIZE")"
  printf -- '- 抓取时间：%s\n\n' "$FETCH_TIME"
  if [ "$SKIPPED" != "无" ]; then printf '跳过的版本：%s（一次跨多版本只发行最新）\n\n' "$SKIPPED"; fi
  if [ -n "$UP_BODY" ]; then printf '【上游更新说明】\n\n%s\n\n' "$UP_BODY"; fi
  printf '【归档文件】\n'
  for item in "${APK_LIST[@]}"; do IFS='|' read -r n _ _ _ _ <<< "$item"; printf -- '- %s\n' "$n"; done
  printf -- '- manifest.txt：归档清单\n'
} > release-notes.md

if [ "$DRY_RUN" = 1 ]; then
  say "[DRY_RUN] 演练结束：将创建 Release「${REL_TITLE}」（tag ${TAG}），资产：$(printf '%s ' "$(printf '%s\n' "${APK_LIST[@]}" | cut -d'|' -f1 | tr '\n' ' ')") manifest.txt"
  exit 0
fi

# ============================================================================
# 7) 创建 tag（若缺）+ Release + 上传资产（最多重试 3 次）
# ============================================================================
TARGET_SHA=""
tcode=$(gh_code GET "/repos/${UPSTREAM_REPO}/git/ref/tags/${TAG}" up_tag.json)
if [ "$tcode" = 200 ]; then
  obj_sha=$(jq -r '.object.sha' up_tag.json); obj_type=$(jq -r '.object.type' up_tag.json)
  if [ "$obj_type" = "tag" ]; then
    gh_code GET "/repos/${UPSTREAM_REPO}/git/tags/${obj_sha}" up_tagobj.json >/dev/null || true
    TARGET_SHA=$(jq -r '.object.sha // empty' up_tagobj.json 2>/dev/null || true)
  else
    TARGET_SHA="$obj_sha"
  fi
fi

REL_ID=""
for ((i = 1; i <= MAX_RETRY; i++)); do
  code=$(gh_code GET "/repos/${FORK_REPO}/releases/tags/${TAG}" fork_rel.json)
  if [ "$code" = 200 ]; then REL_ID=$(jq -r '.id' fork_rel.json); break; fi
  payload=$(jq -n --arg t "$TAG" --arg n "$REL_TITLE" \
    --arg b "$(cat release-notes.md)" --arg s "$TARGET_SHA" \
    'if $s == "" then {tag_name:$t,name:$n,body:$b} else {tag_name:$t,name:$n,body:$b,target_commitish:$s} end')
  code=$(gh_code POST "/repos/${FORK_REPO}/releases" fork_rel.json "$payload")
  if [ "$code" = 201 ]; then REL_ID=$(jq -r '.id' fork_rel.json); break; fi
  say "创建 Release 失败（HTTP $code，第 $i/$MAX_RETRY 次）"
  if [ -n "$TARGET_SHA" ]; then
    gh_code GET "/repos/${FORK_REPO}/commits/main" fork_head.json >/dev/null || true
    TARGET_SHA=$(jq -r '.sha // empty' fork_head.json 2>/dev/null || true)
  fi
  sleep $((i * 5))
done
[ -n "$REL_ID" ] || die "创建 Release 失败（已重试 ${MAX_RETRY} 次），本地已保留全部文件"
say "Release 就绪：id=${REL_ID}"

upload_asset() { # $1=rel_id $2=文件
  local rel_id="$1" file="$2" name i
  name=$(basename "$file")
  gh_code GET "/repos/${FORK_REPO}/releases/${rel_id}/assets" assets.json >/dev/null || true
  if jq -e --arg n "$name" '.[]? | select(.name == $n)' assets.json >/dev/null 2>&1; then
    say "资产已存在，跳过：$name"; return 0
  fi
  for ((i = 1; i <= MAX_RETRY; i++)); do
    if curl -fsSL -X POST \
      -H "Authorization: Bearer ${GH_TOKEN:-}" -H "Accept: application/vnd.github+json" \
      -H "Content-Type: application/octet-stream" \
      --data-binary "@$file" \
      "https://uploads.github.com/repos/${FORK_REPO}/releases/${rel_id}/assets?name=$(jq -rn --arg v "$name" '$v|@uri')"; then
      say "资产上传完成：$name"; return 0
    fi
    say "资产上传失败：$name（第 $i/$MAX_RETRY 次）"; sleep $((i * 5))
  done
  return 1
}
ASSETS_FAIL=0
for item in "${APK_LIST[@]}"; do
  IFS='|' read -r n _ _ _ _ <<< "$item"
  [ -f "$n" ] || continue
  upload_asset "$REL_ID" "$n" || ASSETS_FAIL=1
done
upload_asset "$REL_ID" "manifest.txt" || ASSETS_FAIL=1
[ "$ASSETS_FAIL" = 0 ] || die "部分资产上传失败（已重试 ${MAX_RETRY} 次），本地已保留全部文件，Release ${REL_ID} 可能不完整"

# 对齐 fork tag 到上游 tag 指向的提交（release 建立时若 sync 推送失败，tag 可能落在 fork HEAD；
# sync 恢复、上游提交进入 fork 后此步自动纠正；仍失败则下次运行自愈）
if [ -n "$TARGET_SHA" ]; then
  acode=$(gh_code PATCH "/repos/${FORK_REPO}/git/refs/tags/${TAG}" tag_align.json "{\"sha\":\"${TARGET_SHA}\",\"force\":true}")
  if [ "$acode" = 200 ]; then
    say "tag ${TAG} 已对齐上游指向的提交 ${TARGET_SHA:0:12}"
  else
    say "提示：tag ${TAG} 暂未对齐上游提交（HTTP $acode，上游对象尚未进入 fork；待 sync 正常后下次运行自愈）"
  fi
fi

REL_URL="https://github.com/${FORK_REPO}/releases/tag/${TAG}"
say ""
say "==================== 发行完成 ===================="
say "版本号 : ${TAG}"
say "总体积 : ${TOTAL_SIZE} 字节（约 $(mb_of "$TOTAL_SIZE") MB）"
for item in "${APK_LIST[@]}"; do IFS='|' read -r n sz sha _ _ <<< "$item"; say "  - ${n}：${sz} 字节，SHA-256 ${sha}"; done
say "Release: ${REL_URL}"
if [ "$SKIPPED" != "无" ]; then say "跳过的版本：${SKIPPED}"; fi
say "=================================================="
note ""
note "## Mika-b 自动发行完成"
note "- 版本：${TAG}"
note "- 总体积：${TOTAL_SIZE} 字节（约 $(mb_of "$TOTAL_SIZE") MB）"
for item in "${APK_LIST[@]}"; do IFS='|' read -r n sz sha _ _ <<< "$item"; note "  - ${n}：${sz} 字节，SHA-256 ${sha}"; done
note "- Release：${REL_URL}"
if [ "$SKIPPED" != "无" ]; then note "- 跳过的版本：${SKIPPED}（一次跨多版本只发行最新）"; fi
