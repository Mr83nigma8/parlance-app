package app.parlance.core.vault

/** Errors from the vault. Their messages never include anything about a person. */
sealed class VaultException(message: String, cause: Throwable? = null) : Exception(message, cause)

class ConnectionNotFoundException : VaultException("That Connection doesn't exist.")

/** The item exists in another Connection, or not at all; which one is never revealed. */
class NotInThisConnectionException : VaultException("That item isn't part of this Connection.")

/** A request tried to reach a second Connection. */
class CrossConnectionAccessException : VaultException("A vault request can only reach one Connection.")

class ChannelAlreadyLinkedException : VaultException("That handle is already linked to this Connection.")

/** The handle belongs to someone else. Which Connection is never revealed. */
class ChannelLinkedElsewhereException :
    VaultException("That handle is linked to another Connection. Merge or split them first.")

class ProposalNotFoundException :
    VaultException("That change was already confirmed or cancelled, or was never proposed.")

class ProposalExpiredException :
    VaultException("That change waited too long for confirmation. Propose it again.")

class ProposalOutdatedException :
    VaultException("The Connections changed after this was proposed. Propose it again.")

/**
 * The vault's key can't be read, for example because the Keystore key is gone or the key file is
 * damaged. The vault stays locked rather than replace the key, which would lose the data for good.
 */
class VaultKeyUnavailableException(cause: Throwable? = null) :
    VaultException("The vault's key can't be read, so the vault stays locked.", cause)
