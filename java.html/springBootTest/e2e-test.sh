#!/bin/bash
# 环境自带 HTTP_PROXY，会把 127.0.0.1 的请求也发到代理，导致 "upstream connect failed"
unset http_proxy https_proxy HTTP_PROXY HTTPS_PROXY all_proxy ALL_PROXY
cd /d/workSpace/html/java.html/springBootTest
env -u SERVER__PORT -u SERVER__HOST ./mvnw.cmd spring-boot:run > e2e-server.log 2>&1 &
PID=$!
OK=0
for i in $(seq 1 50); do
  if grep -q "Started SpringBootTestApplication" e2e-server.log 2>/dev/null; then echo "STARTED after ${i}s"; OK=1; break; fi
  if grep -q "APPLICATION FAILED\|BUILD FAILURE" e2e-server.log 2>/dev/null; then echo "SERVER_FAILED"; tail -30 e2e-server.log; kill $PID 2>/dev/null; exit 1; fi
  sleep 1
done
if [ "$OK" != "1" ]; then echo "START_TIMEOUT"; tail -20 e2e-server.log; kill $PID 2>/dev/null; exit 1; fi
sleep 1
B=http://127.0.0.1:9090/api
J="Content-Type: application/json"

echo "=== 1. health ==="
curl.exe -sS --noproxy '*' -m 8 "$B/health"; echo ""

echo "=== 2. 第三方登录 QQ ==="
R=$(curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -d '{"provider":"qq"}' "$B/auth/social")
echo "$R"
TOK=$(echo "$R" | grep -o '"token":"[^"]*"' | head -1 | cut -d'"' -f4)
echo "TOKEN_LEN=${#TOK}"
A="Authorization: Bearer $TOK"

echo "=== 3. 第三方登录 微信 / 邮箱 / 非法 ==="
for P in wechat email bad; do
  echo -n "[$P] "; curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -d "{\"provider\":\"$P\"}" "$B/auth/social" | grep -o '"success":[a-z]*\|"message":"[^"]*"' | tr '\n' ' '; echo ""
done

echo "=== 4. 未登录上报听雨（应失败）==="
curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -d '{"score":100}' "$B/profile/rain"; echo ""

echo "=== 5. 修改昵称 ==="
curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -H "$A" -d '{"nickname":"听雨阁主"}' "$B/profile/nickname"; echo ""
echo "=== 6. 个人中心摘要（验证昵称生效）==="
curl.exe -sS --noproxy '*' -m 8 -H "$A" "$B/profile" | grep -o '"nickname":"[^"]*"\|"account":"[^"]*"' | tr '\n' ' '; echo ""

echo "=== 7. 上报听雨 650 分（应新纪录）==="
curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -H "$A" -d '{"score":650}' "$B/profile/rain"; echo ""
echo "=== 8. 再报 300 分（应保留 650，非新纪录）==="
curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -H "$A" -d '{"score":300}' "$B/profile/rain"; echo ""

echo "=== 9. 成就墙：听雨知音应解锁 ==="
curl.exe -sS --noproxy '*' -m 8 -H "$A" "$B/profile/achievements" > e2e-ach.json
node -e "const d=require('./e2e-ach.json');const r=(d.data&&d.data.items||[]).find(x=>x.code==='rain');console.log('success='+d.success+' unlocked='+(d.data&&d.data.unlocked)+' total='+(d.data&&d.data.total));console.log('rain='+JSON.stringify(r));" 2>/dev/null || cat e2e-ach.json

echo "=== 10. me 接口 ==="
curl.exe -sS --noproxy '*' -m 8 -H "$A" "$B/auth/me"; echo ""

echo "=== 11. 邮箱验证码（未配 SMTP -> 演示码） ==="
MAIL="e2e$(date +%s)@boonie.demo"
ACC="mail$(date +%s)"
ER=$(curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -d "{\"email\":\"$MAIL\"}" "$B/auth/email-code")
echo "$ER"
DC=$(echo "$ER" | grep -o '"demoCode":"[^"]*"' | head -1 | cut -d'"' -f4)
echo "DEMO_CODE=$DC"

echo "=== 12. 错误验证码注册（应失败） ==="
curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -d "{\"account\":\"$ACC\",\"password\":\"test123456\",\"email\":\"$MAIL\",\"emailCode\":\"000000\"}" "$B/auth/register-by-email"; echo ""

echo "=== 13. 邮箱验证码注册（应成功） ==="
curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -d "{\"account\":\"$ACC\",\"password\":\"test123456\",\"email\":\"$MAIL\",\"emailCode\":\"$DC\"}" "$B/auth/register-by-email" | grep -o '"success":[a-z]*\|"message":"[^"]*"' | tr '\n' ' '; echo ""

echo "=== 14. 同一验证码二次使用（应失败，一次性） ==="
curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -d "{\"account\":\"${ACC}x\",\"password\":\"test123456\",\"email\":\"$MAIL\",\"emailCode\":\"$DC\"}" "$B/auth/register-by-email"; echo ""

echo "=== 15. 新账号可正常登录 ==="
curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -d "{\"account\":\"$ACC\",\"password\":\"test123456\"}" "$B/auth/login" | grep -o '"success":[a-z]*\|"message":"[^"]*"' | tr '\n' ' '; echo ""

echo "=== 16. 无效邮箱 / 空参数（应被拒绝） ==="
for E in "not-an-email" ""; do
  echo -n "[$E] "; curl.exe -sS --noproxy '*' -m 8 -X POST -H "$J" -d "{\"email\":\"$E\"}" "$B/auth/email-code" | grep -o '"success":[a-z]*\|"message":"[^"]*"' | tr '\n' ' '; echo ""
done

echo "=== DONE ==="
kill $PID 2>/dev/null
sleep 1
exit 0
