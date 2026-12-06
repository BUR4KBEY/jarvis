package dev.burakbey.jarvis.shizuku

import android.os.Parcel
import android.os.Parcelable

/** A finished shell command. [exitCode] is [TIMEOUT_EXIT] when it was killed for running too long. */
data class ExecResult(val exitCode: Int, val stdout: String, val stderr: String) : Parcelable {
    override fun describeContents() = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(exitCode)
        dest.writeString(stdout)
        dest.writeString(stderr)
    }

    companion object CREATOR : Parcelable.Creator<ExecResult> {
        const val TIMEOUT_EXIT = 124 // same as coreutils `timeout`

        override fun createFromParcel(source: Parcel) =
            ExecResult(source.readInt(), source.readString().orEmpty(), source.readString().orEmpty())

        override fun newArray(size: Int) = arrayOfNulls<ExecResult>(size)
    }
}
