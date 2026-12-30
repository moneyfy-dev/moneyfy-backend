# Complete registered profiles and independent insurer results

Registered users must complete their personal profile before vehicle lookup, manual lookup or plan lookup. Missing fields return HTTP 428 with code PROFILE_INCOMPLETE and missingRequiredFields. Names, email, Chilean mobile phone, date of birth and a structured domicile are required. Photo remains optional. Date of birth uses America/Santiago and permits only 19 through 89 completed years. Existing profiles are not populated with guessed data.

## Profile contract

The existing multipart user update accepts name, surname, phone, dateOfBirth (YYYY-MM-DD), streetName, building (positive integer), regionCode, city and communeCode; profilePicture remains optional. address is composed server-side from the validated street and building. Mongo personalData.structuredAddress preserves countryCode, regionCode, region, city, communeCode, commune, provinceCode, province, streetName and building.

Authenticated USER endpoints GET /locations/fdi/regions and GET /locations/fdi/communes?regionCode=13 expose the insurer's paginated territory catalog. Canonical names, region/commune membership and codes are validated before writes; provider failure returns 503 without modifying the profile. Catalog caches expire after 15 minutes. Leading zeroes are preserved.

FID Territory countryId and Deal countryCode are different namespaces: the existing configured Deal countryCode is 15. Region codes have two digits; commune codes have five. Territory has no city code. City is stored as an independent required string; province codes must never be substituted for a fictional city code.

Official references: https://developer.fidseguros.com/apis/6463b09acfd32800013e8cf8/documentation/ and https://developer-portal-files.fidseguros.com/Documentacion/Deal%20API%20openapi.yaml . Live QA catalog reads confirmed the schema; no secret is included here.

## Quote isolation

Provider exceptions return an empty result for that insurer only. FID diagnostics identify stage and HTTP status without upstream bodies or credentials. The web aggregates successful providers and shows the failed provider's warning. Neither returning plans displays no tariffs. A registered user's address is sent as buyer address only following explicit UI confirmation; identities are not inferred.

BCI QA1 configuration, official PDF/payment email behavior, Pendiente state and historical uncertain-emission reservations are unchanged.

## Validation and release

Selected Maven suite: 158 tests, zero failures/errors, one pre-existing integration skip; WAR built. Tests cover Mongo structured-address round trip, membership, age boundaries, incomplete-profile gates, catalog pagination/failure and provider isolation. Browser fixture validation is documented in the companion web change and does not establish a real QA quote.

Release must be coordinated with the companion webapp. The existing public web version has no structured profile editor. GitHub web workflows currently only build/test/package; production environment contains no deployment secrets and GitHub reports no deployments. Do not publish the restrictive backend gate ahead of the compatible public web. A real public-site test remains pending web activation.
