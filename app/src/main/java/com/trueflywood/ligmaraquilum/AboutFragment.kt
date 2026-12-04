package com.trueflywood.ligmaraquilum

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment

class AboutFragment : Fragment() {
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_about, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val context = requireContext()
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val versionName = packageInfo.versionName ?: "?"
        val versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) {
            packageInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }

        view.findViewById<TextView>(R.id.aboutVersion).text =
            getString(R.string.about_version_line, versionName, versionCode.toInt())

        view.findViewById<TextView>(R.id.aboutDetails).text = buildString {
            appendLine(getString(R.string.about_purpose))
            appendLine()
            appendLine(getString(R.string.about_package, context.packageName))
            appendLine(getString(R.string.about_min_sdk))
            appendLine(getString(R.string.about_aquilum))
            appendLine()
            appendLine(getString(R.string.about_repo))
            appendLine("https://github.com/trueflywood/ligmar_aquilum")
            appendLine()
            append(getString(R.string.about_license_note))
        }
    }
}
