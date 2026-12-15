$ErrorActionPreference = "Stop"

$backend = $PSScriptRoot

$services = @(
  @{ Module = "services.iam.main:app";              Port = 5201 },
  @{ Module = "services.user.main:app";             Port = 5202 },
  @{ Module = "services.tenant.main:app";           Port = 5203 },
  @{ Module = "services.file.main:app";             Port = 5204 },
  @{ Module = "services.notification.main:app";     Port = 5205 },
  @{ Module = "services.audit.main:app";            Port = 5206 },
  @{ Module = "services.agent_registry.main:app";   Port = 5211 },
  @{ Module = "services.agent_lifecycle.main:app";  Port = 5212 },
  @{ Module = "services.agent_execution.main:app";  Port = 5213 },
  @{ Module = "services.agentops.main:app";         Port = 5214 },
  @{ Module = "services.release_manager.main:app";  Port = 5215 },
  @{ Module = "runtimes.dsh_adapter.main:app";      Port = 5221 },
  @{ Module = "runtimes.langgraph_adapter.main:app"; Port = 5222 },
  @{ Module = "services.gateway.main:app";          Port = 3000 }
)

$procs = @()
try {
  foreach ($service in $services) {
    $arguments = @("-m", "uvicorn", $service.Module, "--host", "127.0.0.1", "--port", $service.Port)
    $procs += Start-Process -FilePath "python" -ArgumentList $arguments -WorkingDirectory $backend -PassThru -NoNewWindow
    Write-Host "[EAP] started $($service.Module) on port $($service.Port)"
  }
  Write-Host "[EAP] gateway ready at http://localhost:3000"
  Wait-Process -Id ($procs | ForEach-Object { $_.Id })
}
finally {
  foreach ($proc in $procs) {
    if (-not $proc.HasExited) {
      Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue
    }
  }
}
