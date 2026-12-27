namespace Jellyfin.Plugin.SelectionTvPrivate;

public sealed class PrivateUploadsConfig
{
    public string ForumUrl { get; set; } = "https://kebekmac.forum-canada.com/";
    public int ForumId { get; set; } = 4;
    public string Username { get; set; } = "";
    public string Password { get; set; } = "";
    public int WindowHours { get; set; } = 24;
    public string? SensCritiqueMoviesPath { get; set; }
    public string? SensCritiqueSeriesPath { get; set; }
    public List<string>? FavoriteDirectors { get; set; }
    public string? MesEcransTvPath { get; set; }
    public string? MesEcransReviewsPath { get; set; }
}

public sealed class ForumUploadItem
{
    public string TopicTitle { get; set; } = "";
    public string TopicUrl { get; set; } = "";
    public string TitleGuess { get; set; } = "";
    public int? Year { get; set; }
    public string? DirectorGuess { get; set; }
    public DateTimeOffset? ActivityAt { get; set; }
    public string? Author { get; set; }
}

public sealed class ForumUploadsEnvelope
{
    public DateTimeOffset GeneratedAt { get; set; }
    public int WindowHours { get; set; }
    public int SourceCount { get; set; }
    public IReadOnlyList<ForumUploadItem> Items { get; set; } = Array.Empty<ForumUploadItem>();
}


public sealed class MetadataEnrichmentRequest
{
    public string Title { get; set; } = "";
    public int? Year { get; set; }
    public string? Director { get; set; }
    public string? TopicTitle { get; set; }
    public string? ImdbId { get; set; }
}

public sealed class MetadataEnrichmentResult
{
    public string? MatchedTitle { get; set; }
    public string? ImdbId { get; set; }
    public string? ImdbUrl { get; set; }
    public string? ImdbRating { get; set; }
    public string? SensCritiqueUrl { get; set; }
    public string? SensCritiqueRating { get; set; }
    public string? ImageUrl { get; set; }
}

public sealed class WatchlistItem
{
    public string Key { get; set; } = "";
    public string Title { get; set; } = "";
    public string? Year { get; set; }
    public string? ImdbId { get; set; }
    public string? Context { get; set; }
    public string? Badge { get; set; }
    public string? Url { get; set; }
    public DateTimeOffset AddedAt { get; set; } = DateTimeOffset.UtcNow;
}

public sealed class WatchlistEnvelope
{
    public DateTimeOffset UpdatedAt { get; set; }
    public IReadOnlyList<WatchlistItem> Items { get; set; } = Array.Empty<WatchlistItem>();
}

public sealed class PersonalRatedItem
{
    public string Title { get; set; } = "";
    public double Rating { get; set; }
    public bool Heart { get; set; }
}

public sealed class PersonalSignalsEnvelope
{
    public IReadOnlyList<string> Wishes { get; set; } = Array.Empty<string>();
    public IReadOnlyList<string> FavoriteDirectors { get; set; } = Array.Empty<string>();
    public IReadOnlyList<PersonalRatedItem> Rated { get; set; } = Array.Empty<PersonalRatedItem>();
}

public sealed class MesEcransReviewRequest
{
    public string Title { get; set; } = "";
    public int? Year { get; set; }
    public string? JellyfinId { get; set; }
    public string Verdict { get; set; } = "";
    public int? Rating { get; set; }
    public string? Comment { get; set; }
}

public sealed class MesEcransReviewItem
{
    public string Date { get; set; } = "";
    public string Title { get; set; } = "";
    public int? Year { get; set; }
    public string? JellyfinId { get; set; }
    public string Verdict { get; set; } = "";
    public int? Rating { get; set; }
    public string? Comment { get; set; }
}

public sealed class MesEcransReviewsEnvelope
{
    public DateTimeOffset UpdatedAt { get; set; }
    public IReadOnlyList<MesEcransReviewItem> Items { get; set; } = Array.Empty<MesEcransReviewItem>();
}
