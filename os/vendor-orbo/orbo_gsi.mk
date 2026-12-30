# Orbo OS Stage 7b - GSI product snippet (vendor/orbo).
#
# Source-tree configuration for a Linux AOSP/LineageOS GSI build. It has not
# been built into an image or booted here; see README.md.
#
# Inherit this file from the GSI product makefile after the stock product
# include so the Orbo modules are appended to the product package list:
#   $(call inherit-product, vendor/orbo/orbo_gsi.mk)

# Overridable identity properties. Defaults: GSI variant, Orbo 1.0.
ORBO_OS_VARIANT ?= gsi
ORBO_VERSION ?= 1.0

PRODUCT_PACKAGES += \
    OrboLauncher \
    OrboNotes \
    OrboFiles \
    OrboGallery \
    OrboDialer \
    OrboMessages \
    OrboStore \
    OrboLink \
    OrboThemeOverlay \
    OrboSystemUiOverlay

PRODUCT_PROPERTY_OVERRIDES += \
    ro.orbo.os.variant=$(ORBO_OS_VARIANT) \
    ro.orbo.version=$(ORBO_VERSION)

# PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST:
# No entries are added on purpose. The apps are product_specific (privileged
# OrboLauncher under product/priv-app, the rest under product/app) and RROs
# default to the product partition, so every Orbo artifact lands under
# system/product/... which AOSP gsi_release.mk already allows via
# "system/product/%" (plus "system/system_ext/%"). Re-adding those paths makes
# modern LineageOS builds fail on redundant allowed-list entries. Only if a
# custom GSI product uses a stricter path check and reports an Orbo artifact
# path, add that exact path to PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST.
