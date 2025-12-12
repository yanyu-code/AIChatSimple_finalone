# API 测试脚本
Write-Host "=== 火山引擎 API 测试 ===" -ForegroundColor Cyan

# 配置信息
$apiUrl = "https://ark.cn-beijing.volces.com/api/v3/chat/completions"
$apiKey = "05f8e890-dd46-45bf-849a-5378f20a9ff9"
$modelName = "Doubao-Seed-1.6"

Write-Host "目标API: $apiUrl" -ForegroundColor Yellow
Write-Host "使用模型: $modelName" -ForegroundColor Yellow

# 设置请求头
$headers = @{
    "Content-Type" = "application/json"
    "Authorization" = "Bearer $apiKey"
}

# 构建请求体
$body = @{
    "model" = $modelName
    "messages" = @(
        @{
            "role" = "user"
            "content" = "你好，请简单介绍一下你自己"
        }
    )
} | ConvertTo-Json -Depth 5

Write-Host "`n请求体内容:" -ForegroundColor Green
Write-Host $body

Write-Host "`n正在发送请求..." -ForegroundColor Yellow

# 发送请求
try {
    $startTime = Get-Date
    $response = Invoke-RestMethod -Uri $apiUrl -Method Post -Headers $headers -Body $body
    $endTime = Get-Date
    $elapsed = ($endTime - $startTime).TotalSeconds
    
    Write-Host "`n✅ 请求成功！" -ForegroundColor Green
    Write-Host "响应时间: $elapsed 秒" -ForegroundColor Cyan
    
    Write-Host "`n=== 响应内容 ===" -ForegroundColor Cyan
    $response
    
    # 提取回复内容
    if ($response.choices) {
        Write-Host "`n=== AI 回复 ===" -ForegroundColor Green
        $response.choices[0].message.content
    }
    
} catch {
    Write-Host "`n❌ 请求失败！" -ForegroundColor Red
    Write-Host "错误信息: $($_.Exception.Message)" -ForegroundColor Red
    
    # 尝试获取更多错误信息
    if ($_.Exception.Response) {
        $errorStream = $_.Exception.Response.GetResponseStream()
        $reader = New-Object System.IO.StreamReader($errorStream)
        $errorBody = $reader.ReadToEnd()
        Write-Host "响应内容: $errorBody" -ForegroundColor Red
    }
}

Write-Host "`n=== 测试结束 ===" -ForegroundColor Cyan
Pause