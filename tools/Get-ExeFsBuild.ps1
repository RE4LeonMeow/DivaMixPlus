# Print only NSO module metadata from a local ExeFS directory.
[CmdletBinding()]
param([Parameter(Mandatory)][string]$ExeFs)
$ErrorActionPreference = 'Stop'
$modules = @(Get-ChildItem -LiteralPath $ExeFs -File |
    Where-Object Name -Match '^(main|rtld|sdk|subsdk[0-9]+)$' | Sort-Object Name)
if ('main' -notin $modules.Name) { throw 'Expected an ExeFS directory containing main.' }
foreach ($module in $modules) {
    $reader = [IO.BinaryReader]::new($module.OpenRead())
    try {
        $header = $reader.ReadBytes(256)
        if ($header.Length -ne 256 -or [Text.Encoding]::ASCII.GetString($header, 0, 4) -ne 'NSO0') {
            throw "Invalid NSO header in $($module.Name)."
        }
        [PSCustomObject]@{
            Module = $module.Name
            BuildId = [BitConverter]::ToString($header, 0x40, 32).Replace('-', '').ToLowerInvariant()
            TextBytes = [BitConverter]::ToUInt32($header, 0x18)
            ReadOnlyBytes = [BitConverter]::ToUInt32($header, 0x28)
            DataBytes = [BitConverter]::ToUInt32($header, 0x38)
        }
    } finally { $reader.Dispose() }
}
