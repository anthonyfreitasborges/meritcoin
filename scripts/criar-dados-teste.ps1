<#
  Cria os dados de teste do MeritCoin para apresentar a funcionalidade
  "Histórico e reversão de operações".

  Uso (PowerShell, na pasta do projeto):
    .\scripts\criar-dados-teste.ps1
    .\scripts\criar-dados-teste.ps1 -BaseUrl https://meritcoins.onrender.com -AdminEmail admin@gmail.com -AdminSenha teste123 -EmailBase seuemail@gmail.com

  -EmailBase: gera e-mails do tipo seuemail+professor@gmail.com (todos chegam na sua caixa).
              Use quando o servidor envia e-mail de verdade (Render/Brevo).
  -ReiniciarSemestre: se já houver semestre ativo e o professor estiver sem saldo,
              finaliza o semestre atual e inicia outro para creditar 1.000 MC.

  Pode rodar de novo: se o usuário já existir, o script apenas faz login.
#>
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$AdminEmail = "admin@meritcoin.local",
    [string]$AdminSenha = "admin123",
    [string]$EmailBase = "",
    [string]$Senha = "Senha@123",
    [switch]$ReiniciarSemestre
)
$ErrorActionPreference = "Stop"
$BaseUrl = $BaseUrl.TrimEnd("/")

function Api($metodo, $caminho, $corpo, $token) {
    $headers = @{}
    if ($token) { $headers["Authorization"] = "Bearer $token" }
    $params = @{ Method = $metodo; Uri = "$BaseUrl/api$caminho"; Headers = $headers }
    if ($corpo -ne $null) {
        $json = $corpo | ConvertTo-Json -Depth 5
        $params["Body"] = [System.Text.Encoding]::UTF8.GetBytes($json)
        $params["ContentType"] = "application/json; charset=utf-8"
    }
    try {
        return Invoke-RestMethod @params
    } catch {
        $msg = $_.ErrorDetails.Message
        if (-not $msg) { $msg = $_.Exception.Message }
        throw "Erro em $metodo $caminho -> $msg"
    }
}

function Email($apelido) {
    if ($EmailBase -match '^(.+)@(.+)$') { return "$($Matches[1])+$apelido@$($Matches[2])" }
    return "$apelido@meritcoin.local"
}

function GarantirUsuario($dados) {
    try {
        $u = Api "POST" "/usuarios" $dados $null
        Write-Host "  criado: $($dados.nome)"
        return $u
    } catch {
        if ("$_" -match "cadastrado") {
            $u = Api "POST" "/auth/login" @{ email = $dados.email; senha = $dados.senha } $null
            Write-Host "  já existia, login feito: $($dados.nome)"
            return $u
        }
        throw
    }
}

Write-Host "1) Login do administrador"
$admin = (Api "POST" "/auth/login" @{ email = $AdminEmail; senha = $AdminSenha } $null).token

Write-Host "2) Instituição e curso"
$inst = (Api "GET" "/instituicoes" $null $null) | Where-Object { $_.codigo -eq "PUCMG" } | Select-Object -First 1
if (-not $inst) { $inst = Api "POST" "/instituicoes" @{ nome = "PUC Minas"; codigo = "PUCMG" } $admin }
$curso = (Api "GET" "/cursos?instituicaoId=$($inst.id)" $null $null) | Where-Object { $_.nome -eq "Engenharia de Software" } | Select-Object -First 1
if (-not $curso) { $curso = Api "POST" "/cursos" @{ nome = "Engenharia de Software"; instituicaoId = $inst.id } $admin }

Write-Host "3) Usuários"
$prof = GarantirUsuario @{ nome = "Carlos Mendes"; email = (Email "professor"); senha = $Senha; role = "PROFESSOR";
    cpf = "11144477735"; instituicaoId = $inst.id; cursoId = $curso.id }
$ana = GarantirUsuario @{ nome = "Ana Souza"; email = (Email "ana"); senha = $Senha; role = "ALUNO";
    cpf = "52998224725"; rg = "MG-12.345.678"; endereco = "Rua das Flores, 100 - Belo Horizonte";
    instituicaoId = $inst.id; cursoIds = @($curso.id) }
$bruno = GarantirUsuario @{ nome = "Bruno Lima"; email = (Email "bruno"); senha = $Senha; role = "ALUNO";
    cpf = "39053344705"; rg = "MG-98.765.432"; endereco = "Av. Amazonas, 2000 - Belo Horizonte";
    instituicaoId = $inst.id; cursoIds = @($curso.id) }
$empresa = GarantirUsuario @{ nome = "Cantina Sabor"; email = (Email "empresa"); senha = $Senha; role = "EMPRESA";
    cnpj = "11222333000181" }

Write-Host "4) Semestre (crédito de 1.000 MC ao professor)"
$saldoProf = (Api "GET" "/usuarios/$($prof.id)/saldo" $null $prof.token).saldo
if ($saldoProf -gt 0) {
    Write-Host "  professor já tem $saldoProf MC, semestre não foi alterado"
} else {
    $ativo = (Api "GET" "/admin/semestres" $null $admin) | Where-Object { $_.ativo } | Select-Object -First 1
    if ($ativo -and $ReiniciarSemestre) {
        Api "POST" "/admin/semestres/finalizar" @{} $admin | Out-Null
        Write-Host "  semestre $($ativo.descricao) finalizado"
        $ativo = $null
    }
    if ($ativo) {
        Write-Host "  ATENÇÃO: o semestre $($ativo.descricao) já está ativo e o professor está sem saldo." -ForegroundColor Yellow
        Write-Host "  Rode de novo com -ReiniciarSemestre para creditar as moedas." -ForegroundColor Yellow
    } else {
        $descricao = "Demo " + (Get-Date -Format "yyyy-MM-dd HH:mm")
        $r = Api "POST" "/admin/semestres/iniciar" @{ descricao = $descricao } $admin
        Write-Host "  $($r.mensagem)"
    }
}

Write-Host "5) Vantagens da empresa"
$existentes = Api "GET" "/vantagens" $null $null
foreach ($v in @(
    @{ nome = "Lanche na cantina"; descricao = "Um salgado e um suco na Cantina Sabor."; custoMoedas = 50 },
    @{ nome = "Caneca personalizada"; descricao = "Caneca com o logo do curso, retirada na cantina."; custoMoedas = 120 })) {
    $ja = $existentes | Where-Object { $_.nome -eq $v.nome -and $_.empresaId -eq $empresa.id }
    if ($ja) { Write-Host "  já existia: $($v.nome)"; continue }
    $v["empresaId"] = $empresa.id; $v["fotoUrl"] = $null; $v["politica"] = $null
    Api "POST" "/vantagens" $v $empresa.token | Out-Null
    Write-Host "  criada: $($v.nome) ($($v.custoMoedas) MC)"
}

Write-Host ""
Write-Host "Pronto! Contas para testar (senha de todos: $Senha):" -ForegroundColor Green
@(
    [pscustomobject]@{ Perfil = "Administrador"; Email = $AdminEmail; Senha = $AdminSenha },
    [pscustomobject]@{ Perfil = "Professor"; Email = (Email "professor"); Senha = $Senha },
    [pscustomobject]@{ Perfil = "Aluno"; Email = (Email "ana"); Senha = $Senha },
    [pscustomobject]@{ Perfil = "Aluno"; Email = (Email "bruno"); Senha = $Senha },
    [pscustomobject]@{ Perfil = "Empresa"; Email = (Email "empresa"); Senha = $Senha }
) | Format-Table -AutoSize
