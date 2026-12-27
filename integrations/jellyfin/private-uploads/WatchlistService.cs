using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using MediaBrowser.Common.Configuration;

namespace Jellyfin.Plugin.SelectionTvPrivate;

public sealed class WatchlistService
{
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNameCaseInsensitive = true,
        WriteIndented = true
    };

    private readonly string _configDir;
    private readonly SemaphoreSlim _lock = new(1, 1);

    public WatchlistService(IApplicationPaths applicationPaths)
    {
        _configDir = Path.Combine(applicationPaths.PluginConfigurationsPath, "Jellyfin.Plugin.SelectionTvPrivate");
    }

    public async Task<WatchlistEnvelope> GetAsync(string userKey, CancellationToken cancellationToken)
    {
        await _lock.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            return ReadUnlocked(userKey);
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task<WatchlistEnvelope> UpsertAsync(string userKey, WatchlistItem item, CancellationToken cancellationToken)
    {
        await _lock.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var current = ReadUnlocked(userKey);
            var list = current.Items.ToList();
            var normKey = NormalizeKey(string.IsNullOrWhiteSpace(item.Key) ? item.Title : item.Key);
            if (string.IsNullOrWhiteSpace(normKey))
            {
                return current;
            }

            item.Key = normKey;
            if (item.AddedAt == default)
            {
                item.AddedAt = DateTimeOffset.UtcNow;
            }

            var existingIndex = list.FindIndex(x => NormalizeKey(string.IsNullOrWhiteSpace(x.Key) ? x.Title : x.Key) == normKey);
            if (existingIndex >= 0)
            {
                list[existingIndex] = item;
            }
            else
            {
                list.Insert(0, item);
            }

            var updated = new WatchlistEnvelope
            {
                UpdatedAt = DateTimeOffset.UtcNow,
                Items = list
            };
            WriteUnlocked(userKey, updated);
            return updated;
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task<WatchlistEnvelope> RemoveAsync(string userKey, string key, CancellationToken cancellationToken)
    {
        await _lock.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var current = ReadUnlocked(userKey);
            var normKey = NormalizeKey(key);
            var list = current.Items
                .Where(x => NormalizeKey(string.IsNullOrWhiteSpace(x.Key) ? x.Title : x.Key) != normKey)
                .ToList();

            var updated = new WatchlistEnvelope
            {
                UpdatedAt = DateTimeOffset.UtcNow,
                Items = list
            };
            WriteUnlocked(userKey, updated);
            return updated;
        }
        finally
        {
            _lock.Release();
        }
    }

    private string PathFor(string userKey)
    {
        var safe = Regex.Replace(userKey ?? "default", @"[^a-zA-Z0-9_-]+", "");
        if (string.IsNullOrWhiteSpace(safe))
        {
            safe = "default";
        }

        return Path.Combine(_configDir, $"watchlist-{safe}.json");
    }

    private WatchlistEnvelope ReadUnlocked(string userKey)
    {
        var path = PathFor(userKey);
        if (!File.Exists(path))
        {
            return new WatchlistEnvelope { UpdatedAt = DateTimeOffset.UtcNow, Items = Array.Empty<WatchlistItem>() };
        }

        try
        {
            var parsed = JsonSerializer.Deserialize<WatchlistEnvelope>(File.ReadAllText(path), JsonOptions);
            return parsed ?? new WatchlistEnvelope { UpdatedAt = DateTimeOffset.UtcNow, Items = Array.Empty<WatchlistItem>() };
        }
        catch
        {
            return new WatchlistEnvelope { UpdatedAt = DateTimeOffset.UtcNow, Items = Array.Empty<WatchlistItem>() };
        }
    }

    private void WriteUnlocked(string userKey, WatchlistEnvelope envelope)
    {
        Directory.CreateDirectory(_configDir);
        var path = PathFor(userKey);
        var tmp = path + ".tmp";
        File.WriteAllText(tmp, JsonSerializer.Serialize(envelope, JsonOptions), Encoding.UTF8);
        File.Move(tmp, path, overwrite: true);
    }

    private static string NormalizeKey(string? value)
    {
        if (string.IsNullOrWhiteSpace(value))
        {
            return "";
        }

        var decomposed = value.ToLowerInvariant().Normalize(NormalizationForm.FormD);
        var sb = new StringBuilder(decomposed.Length);
        foreach (var c in decomposed)
        {
            if (CharUnicodeInfo.GetUnicodeCategory(c) != UnicodeCategory.NonSpacingMark)
            {
                sb.Append(char.IsLetterOrDigit(c) ? c : ' ');
            }
        }

        return Regex.Replace(sb.ToString(), @"\s+", " ").Trim();
    }
}
