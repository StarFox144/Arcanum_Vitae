#!/usr/bin/env bash
# Gradle для GitHub Actions: gradle.sh <имя журнала> <задачи Gradle…>
# Сетевой сбой при скачивании Minecraft и библиотек — ещё попытка (всего пять: сервер JEI бывает недоступен минуту-другую), прочие ошибки падают сразу.
# Причина и упавшие игровые тесты попадают аннотациями на страницу запуска: журнал читать не нужно.
set -uo pipefail
name=$1; shift
dir=build/reports/ci; mkdir -p "$dir"
network='Could not (GET|HEAD|download|resolve)|Failed to download|Read timed out|[Cc]onnect(ion)? (timed out|reset|refused)|UnknownHostException|SocketTimeoutException|SSLHandshakeException|status code (403|408|429|5[0-9][0-9])|response code: (403|408|429|5[0-9][0-9])|Too Many Requests|Premature (EOF|end)|checksum|hash mismatch'
for try in 1 2 3 4 5; do
  log="$dir/$name-$try.log"
  ./gradlew "$@" --console=plain 2>&1 | tee "$log" && exit 0
  tests=$(grep -aE ' failed at .*! |Encountered an unexpected exception|Game test server crashed' "$log" | sed -E 's/^.*\]: //' | sort -u | head -8)
  wrong=$(sed -n '/What went wrong/,/^\* Try/p' "$log" | grep -av '^\* Try' | tr -s '\r\n\t ' ' ')
  [ ${#wrong} -gt 700 ] && wrong="${wrong:0:200} … ${wrong: -480}" # сама причина — в конце
  if [ -z "$tests" ] && [ "$try" -lt 5 ] && grep -qaE "$network" "$log"; then
    echo "::warning title=Сеть, попытка $try::$wrong"
    sleep $((try * ${RETRY_PAUSE:-20})); continue
  fi
  if [ -n "$tests" ]; then
    while IFS= read -r line; do echo "::error title=Игровой тест::$line"; done <<< "$tests"
  else
    echo "::error title=Gradle, $name::${wrong:-причина не найдена, см. журнал в test-reports}"
  fi
  exit 1
done
